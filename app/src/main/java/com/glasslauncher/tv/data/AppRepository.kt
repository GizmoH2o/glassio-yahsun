package com.glasslauncher.tv.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

data class AppEntry(val pkg: String, val label: String, val component: ComponentName, val leanback: Boolean)

data class Art(val bmp: ImageBitmap, val transparent: Boolean, val light: Boolean = false, val onLight: ImageBitmap = bmp)

class AppRepository(private val ctx: Context, private val settings: Settings, private val packs: IconPacks, private val icons: IconStore) {
    private val pm: PackageManager = ctx.packageManager
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps

    private val preferred = listOf(
        "space.nuvio.nativelegacy", "com.nuvio.tv", "com.nuvio.app", "com.nuvio.tv.test", "com.nuvioreshaped.tv", "app.onetube.tv", "com.nuvio.livetv", "com.stremio.one", "com.apple.atve.androidtv.appletv",
        "com.google.android.youtube.tv", "com.google.android.apps.youtube.unplugged",
        "com.netflix.ninja", "com.disney.disneyplus", "com.amazon.amazonvideo.livingroom",
        "com.google.android.videos", "com.android.vending",
    )

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            // (Off the main thread: every app's name is read again.)
            val pkg = i?.data?.schemeSpecificPart
            Thread({
                // Updated: its icon may be another one now.
                if (pkg != null) {
                    cache.snapshot().keys.filter { it.endsWith("|$pkg") }.forEach { cache.remove(it) }
                    alive.keys.removeAll { it.endsWith("|$pkg") }
                    packs.changed(pkg, settings.iconPack)
                }
                runCatching { reload() }.onFailure { Glog.w("The apps' list", it) }
            }, "apps-reload").apply { isDaemon = true }.start()
        }
    }

    fun start() {
        reload()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }
        runCatching { ctx.registerReceiver(receiver, f) }
    }

    @Synchronized
    fun reload() {
        val found = linkedMapOf<String, AppEntry>()
        fun scan(category: String, leanback: Boolean) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (ri in pm.queryIntentActivities(intent, 0)) {
                val ai = ri.activityInfo ?: continue
                if (ai.packageName == ctx.packageName) continue
                if (found.containsKey(ai.packageName)) continue
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("").ifBlank { ai.packageName.substringAfterLast('.') }
                found[ai.packageName] = AppEntry(ai.packageName, label, ComponentName(ai.packageName, ai.name), leanback)
            }
        }
        scan(Intent.CATEGORY_LEANBACK_LAUNCHER, true)
        scan(Intent.CATEGORY_LAUNCHER, false)
        // The TV's inputs as dock icons (Settings → Menu & themes → Inputs in the dock).
        if (settings.inputsDock) Inputs.list.value.forEach { i ->
            val pkg = Inputs.PREFIX + i.id
            found[pkg] = AppEntry(pkg, i.label, ComponentName(ctx.packageName, "input"), true)
        }
        if (settings.musicOn && settings.musicDock) found[com.glasslauncher.tv.ui.MusicUi.DOCK_PKG] =
            AppEntry(com.glasslauncher.tv.ui.MusicUi.DOCK_PKG, "Music", ComponentName(ctx.packageName, "music"), true)
        _apps.value = found.values.toList()
    }

    /** Apps in the user's saved order, hidden ones removed unless [includeHidden]. */
    fun ordered(includeHidden: Boolean = false): List<AppEntry> {
        val hidden = settings.hiddenApps.toSet()
        val saved = settings.dockOrder
        val all = _apps.value.filter { it.leanback || settings.showMobileApps || it.pkg in saved }
        val byPkg = all.associateBy { it.pkg }
        val result = mutableListOf<AppEntry>()
        saved.forEach { p -> byPkg[p]?.let(result::add) }
        val rest = all.filter { a -> result.none { it.pkg == a.pkg } }
        val rank = { a: AppEntry -> preferred.indexOf(a.pkg).let { if (it < 0) Int.MAX_VALUE else it } }
        result += rest.sortedWith(compareBy<AppEntry> { rank(it) }.thenBy { it.label.lowercase() })
        return if (includeHidden) result else result.filter { it.pkg !in hidden }
    }

    fun move(pkg: String, delta: Int) {
        val order = ordered(includeHidden = true).map { it.pkg }.toMutableList()
        val i = order.indexOf(pkg)
        if (i < 0) return
        val j = (i + delta).coerceIn(0, order.lastIndex)
        order.removeAt(i); order.add(j, pkg)
        settings.dockOrder = order
    }

    /** Moves an app by [delta] positions among the apps shown beside it: [among], when the TV's inputs have a row of their own. */
    fun moveVisible(pkg: String, delta: Int, among: (String) -> Boolean = { true }) {
        val full = ordered(includeHidden = true).map { it.pkg }.toMutableList()
        val vis = ordered(includeHidden = false).map { it.pkg }.filter(among)
        val i = vis.indexOf(pkg)
        if (i < 0) return
        val j = (i + delta).coerceIn(0, vis.lastIndex)
        if (j == i) return
        val target = vis[j]
        full.remove(pkg)
        val ti = full.indexOf(target)
        full.add(if (delta > 0) ti + 1 else ti, pkg)
        settings.dockOrder = full
    }

    fun toggleHidden(pkg: String) {
        val h = settings.hiddenApps.toMutableList()
        if (!h.remove(pkg)) h.add(pkg)
        settings.hiddenApps = h
    }

    /** Opens [e] (Home Assistant hears it: HaEvents). False when it can't be opened. */
    fun open(ctx: Context, e: AppEntry): Boolean {
        val i = launchIntent(e) ?: return false
        if (runCatching { ctx.startActivity(i) }.isFailure) return false
        HaEvents.playing(ctx, "app", e.label, e.pkg)
        return true
    }

    fun launchIntent(e: AppEntry): Intent? = if (Inputs.isInput(e.pkg) || e.pkg == com.glasslauncher.tv.ui.MusicUi.DOCK_PKG) null else
        (pm.getLeanbackLaunchIntentForPackage(e.pkg) ?: pm.getLaunchIntentForPackage(e.pkg))
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private val cache = object : LruCache<String, Art>(64 * 1024) {
        override fun sizeOf(key: String, value: Art) =
            value.bmp.width * value.bmp.height * (if (value.onLight === value.bmp) 4 else 8) / 1024
    }
    /** Those still on a page after [release]: found again, not made twice. */
    private val alive = java.util.concurrent.ConcurrentHashMap<String, java.lang.ref.WeakReference<Art>>()

    /** How wide an icon is kept: as wide as the widest tile shows it. */
    private val iconWidth: Int get() = android.content.res.Resources.getSystem().displayMetrics
        .let { iconWidthFor(maxOf(it.widthPixels, it.heightPixels)) }

    /** What the icons are made from (the pack, your own, the tiles' size, the focus plate): another one, and they're made again. */
    val artLook: String get() = "${settings.iconPack}|${packs.rev.intValue}|${icons.rev.intValue}|$iconWidth|${settings.focusColor && settings.focusPlate == "light"}"

    private fun cacheKey(e: AppEntry) = "$artLook|${e.pkg}"

    /** Already-decoded artwork, available instantly (no flicker when the dock recomposes). */
    fun cachedArtwork(e: AppEntry): Art? = cacheKey(e).let { cache.get(it) ?: alive[it]?.get() }

    /** Another app is in front: the icons go (about 20 MB), but for the ones a page still holds. */
    fun release() {
        cache.evictAll()
        alive.values.removeAll { it.get() == null }
    }

    /** Custom icon, else the icon pack's, else the app's banner, else its icon. */
    suspend fun artwork(e: AppEntry): Art? {
        val key = cacheKey(e)
        cachedArtwork(e)?.let { cache.put(key, it); return it }
        val onLight = settings.focusColor && settings.focusPlate == "light"
        val width = iconWidth
        return withContext(Dispatchers.Default) {
            runCatching {
                val custom = icons.fileFor(e.pkg)
                val made: Bitmap = if (custom.exists()) {
                    decodeCustom(custom, width) ?: error("bad custom icon")
                } else if (Inputs.isInput(e.pkg)) {
                    Inputs.icon(e.label)
                } else if (e.pkg == com.glasslauncher.tv.ui.MusicUi.DOCK_PKG) {
                    com.glasslauncher.tv.ui.MusicUi.dockIcon()
                } else {
                    val pack = settings.iconPack
                    val d: Drawable = (if (pack.isNotEmpty()) packs.drawableFor(pack, e.component) else null)
                        ?: pm.getActivityInfo(e.component, 0).let { ai -> hiRes(ai) ?: ai.loadBanner(pm) ?: ai.loadIcon(pm) }
                    val iw = d.intrinsicWidth; val ih = d.intrinsicHeight
                    val wide = iw > 0 && ih > 0 && iw.toFloat() / ih > 1.3f
                    d.toBitmap(if (wide) 640 else 256)
                }
                val bmp = shrink(made, width)
                val transparent = isTransparent(bmp)
                val image = bmp.asImageBitmap()
                // The darkened copy only for the light focus plate: nothing else shows it.
                Art(image, transparent, isLight(bmp), if (transparent && onLight) darkenWhites(bmp).asImageBitmap() else image)
                    .also { cache.put(key, it); alive[key] = java.lang.ref.WeakReference(it) }
            }.getOrNull()
        }
    }

    /**
     * The app's banner (or icon) at the highest density it ships: loadBanner() picks the TV's own density
     * (xhdpi, 320×180) and the tile then scales it up, which made icons soft.
     */
    private fun hiRes(ai: android.content.pm.ActivityInfo): Drawable? = runCatching {
        val res = pm.getResourcesForApplication(ai.applicationInfo)
        val banner = if (ai.banner != 0) ai.banner else ai.applicationInfo.banner
        val icon = if (ai.icon != 0) ai.icon else ai.applicationInfo.icon
        val id = if (banner != 0) banner else icon
        if (id == 0) null else res.getDrawableForDensity(id, android.util.DisplayMetrics.DENSITY_XXHIGH, null)
    }.getOrNull()

    /** Your own picture for an app (up to 1600 wide), read at no more than it takes to shrink it well. */
    private fun decodeCustom(f: java.io.File, width: Int): Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= width) sample *= 2
        return android.graphics.BitmapFactory.decodeFile(f.absolutePath, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** No wider than the tiles show it (never made bigger). */
    private fun shrink(b: Bitmap, width: Int): Bitmap =
        if (b.width <= width) b else Bitmap.createScaledBitmap(b, width, (b.height.toLong() * width / b.width).toInt().coerceAtLeast(1), true)

    /** White / light-grey parts (lettering) turn near-black; coloured parts keep their colour. */
    private fun darkenWhites(src: Bitmap): Bitmap {
        val b = src.copy(Bitmap.Config.ARGB_8888, true)
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val p = px[i]; val a = p ushr 24
            if (a == 0) continue
            val r = (p shr 16) and 255; val g = (p shr 8) and 255; val bl = p and 255
            val mx = maxOf(r, g, bl); val mn = minOf(r, g, bl)
            if (mx - mn < 48 && mn > 150) {
                val v = 0x1C + (255 - mn) / 6
                px[i] = (a shl 24) or (v shl 16) or (v shl 8) or (v + 2).coerceAtMost(255)
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
        return b
    }

    /** True when the visible part of the icon is (near) white: it needs darkening on a light plate. */
    private fun isLight(b: Bitmap): Boolean {
        var n = 0; var light = 0
        val stepX = maxOf(1, b.width / 24); val stepY = maxOf(1, b.height / 14)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val p = b.getPixel(x, y)
                if ((p ushr 24) > 160) {
                    n++
                    val r = (p shr 16) and 255; val g = (p shr 8) and 255; val bl = p and 255
                    if (minOf(r, g, bl) > 200 && maxOf(r, g, bl) - minOf(r, g, bl) < 40) light++
                }
                x += stepX
            }
            y += stepY
        }
        return n > 0 && light * 100 / n >= 70
    }

    /** True when a good part of the image is see-through (glyph icons), false for full banners. */
    private fun isTransparent(b: Bitmap): Boolean {
        if (!b.hasAlpha()) return false
        var clear = 0; var total = 0
        val stepX = maxOf(1, b.width / 16); val stepY = maxOf(1, b.height / 10)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) { total++; if ((b.getPixel(x, y) ushr 24) < 40) clear++; x += stepX }
            y += stepY
        }
        return total > 0 && clear * 100 / total >= 35
    }

    private fun Drawable.toBitmap(targetW: Int): Bitmap {
        val iw = intrinsicWidth.takeIf { it > 0 } ?: targetW
        val ih = intrinsicHeight.takeIf { it > 0 } ?: targetW
        val scale = targetW.toFloat() / iw
        val w = targetW; val h = (ih * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        setBounds(0, 0, w, h); draw(c)
        return bmp
    }
}

/**
 * How wide an icon is kept on a screen [screen] wide: Recents' share of it (a fifth), wider than the dock's tiles and the
 * Apps folder's; never over 640, what the banners are drawn at. Pure.
 */
internal fun iconWidthFor(screen: Int): Int = (screen / 5).coerceIn(160, 640)
