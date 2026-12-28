package com.glasslauncher.tv.net

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import com.glasslauncher.tv.GlassApp
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * The phone remote's Remote and Watch tabs: what the TV tells it (who's watching, what's on, the volume, Keep watching,
 * the apps) and what it asks of the TV (another profile, a title opened, a show asked for). The buttons themselves are
 * key presses ([PhoneServer]'s /api/key).
 */
internal class PhoneRemoteApi(private val app: GlassApp) {
    private val main = Handler(Looper.getMainLooper())

    /** Run on the TV's main thread (the screens' state), and wait for it. */
    internal fun <T> onMain(f: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return f()
        val box = java.util.concurrent.ArrayBlockingQueue<Result<T>>(1)
        main.post { box.put(runCatching(f)) }
        return box.poll(5, java.util.concurrent.TimeUnit.SECONDS)?.getOrThrow() ?: error("The TV is busy, try again")
    }

    /** Keep watching: Glassio's titles and the other video apps', as you watched them. */
    internal fun kept() = com.glasslauncher.tv.data.AppLists.joined(app.cw.items.value, com.glasslauncher.tv.data.AppsWatching.items.value, app.cw.allFinished()).sortedByDescending { it.watchedAt }

    /** Watch: Keep watching (the current profile's) and the apps on Home, in their order. */
    fun watch(): JSONObject {
        val keep = JSONArray()
        kept().take(20).forEach { h ->
            keep.put(JSONObject().put("key", h.key).put("title", h.name).put("sub", h.sub).put("poster", h.poster.ifBlank { if (h.background.startsWith("file:")) "/api/keep/art?key=" + java.net.URLEncoder.encode(h.key, "UTF-8") else h.background })
                .put("art", h.background.takeIf { it.startsWith("http") } ?: if (h.background.startsWith("file:")) "/api/keep/art?key=" + java.net.URLEncoder.encode(h.key, "UTF-8") else "")
                .put("progress", h.progress.toDouble()).put("live", com.glasslauncher.tv.data.LiveCards.isLive(h)))
        }
        val apps = JSONArray()
        topApps(8).forEach { apps.put(JSONObject().put("pkg", it.pkg).put("label", it.label)) }
        return JSONObject().put("profile", app.profiles.current().name).put("keep", keep).put("apps", apps).put("live", liveRecent())
    }

    /**
     * Live TV's recently watched channels (the one last on first), with what's on each: as the TV's Live TV tab
     * shows them. Pictures only from the internet (the phone can't open the TV's own files). Empty: no Live TV.
     */
    private fun liveRecent(): JSONArray {
        val out = JSONArray()
        val page = runCatching { com.glasslauncher.tv.live.LiveHome.page(app) }.getOrNull() ?: return out
        fun web(u: String?) = u?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
        (listOfNotNull(page.last) + page.recent).distinctBy { it.channel }.take(13).forEach { a ->
            out.put(JSONObject().put("id", a.channel).put("num", a.number).put("name", a.channelName).put("title", a.title)
                .put("art", web(a.art)).put("logo", logo(a.channel, a.logo)).put("start", a.start).put("end", a.end).put("live", a.live))
        }
        return out
    }

    /** The channels' logos the page was told of: fetched by the TV itself, as their addresses may carry the login. */
    private val logos = java.util.Collections.synchronizedMap(HashMap<Int, String>())
    private val logoBytes = object : android.util.LruCache<Int, ByteArray>(2 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: ByteArray) = value.size
    }

    /** Where the page finds a channel's logo; "" without one. */
    fun logo(channel: Int, url: String?): String {
        if (url.isNullOrBlank()) return ""
        if (logos.put(channel, url) != url) logoBytes.remove(channel)
        return "/api/live/logo?id=$channel"
    }

    fun logoOf(channel: Int): ByteArray? {
        logoBytes.get(channel)?.let { return it }
        val url = logos[channel] ?: return null
        val got = runCatching {
            if (url.startsWith("file:")) java.io.File(java.net.URI(url)).readBytes()
            else {
                val c = java.net.URL(url).openConnection()
                c.connectTimeout = 5000; c.readTimeout = 8000
                c.getInputStream().use { it.readNBytesUpTo(700 * 1024) }
            }
        }.getOrNull() ?: return null
        logoBytes.put(channel, got)
        return got
    }

    private fun java.io.InputStream.readNBytesUpTo(max: Int): ByteArray? {
        val o = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = read(buf)
            if (n < 0) return o.toByteArray()
            o.write(buf, 0, n)
            if (o.size() > max) return null
        }
    }

    /** Another profile on: as Who's watching does on the TV. Leaving a kids profile needs its PIN: on the TV only. */
    fun profile(id: String): String = onMain {
        val p = app.profiles
        val now = p.current()
        val to = p.all().firstOrNull { it.id == id } ?: error("No such profile")
        if (to.id == now.id) return@onMain to.name
        require(!now.kids) { "Kids mode: switch on the TV (it asks for the PIN)" }
        p.switchTo(to.id)
        Thread { com.glasslauncher.tv.live.LiveHome.followProfile(app, to.name, to.kids) }.start()
        app.cw.rebuild(); app.cw.syncNuvioNow(); app.cw.syncStremioNow(); app.cw.syncTraktNow()
        app.shelf.rebuild()
        app.homeRev.intValue++
        to.name
    }

    /** A Keep watching title opened on the TV: as OK on its card (resumes in its app, or its page). */
    fun open(key: String): String = onMain {
        val item = kept().firstOrNull { it.key == key } ?: error("It's not in Keep watching any more")
        bringHome()
        if (com.glasslauncher.tv.data.LiveCards.isLive(item)) com.glasslauncher.tv.data.LiveCards.open(app, item)
        else if (com.glasslauncher.tv.data.AppsWatching.isIt(item)) com.glasslauncher.tv.data.AppsWatching.open(app, item)
        else if (app.settings.cwOk == "resume" && com.glasslauncher.tv.data.VodCards.isIt(item))
            com.glasslauncher.tv.data.VodCards.resume(app, item) { app.requestTitle.value = item }
        else if (app.settings.cwOk == "resume" && com.glasslauncher.tv.data.NuvioLaunch.playable(app, app.settings))
            com.glasslauncher.tv.data.NuvioLaunch.resume(app, app.settings, app.http, item)
        else app.requestTitle.value = item
        item.name
    }

    /**
     * Ask for a show: the TV's Search, on All, with what was typed or said. The words go with the launch, so the home
     * screen that comes up takes them (not another copy of it in an app's task).
     */
    fun ask(q: String): String {
        val words = q.trim().take(120)
        require(words.isNotEmpty()) { "Type or say a show" }
        app.startActivity(homeIntent().putExtra("open_search", words).putExtra("open_search_filter", "all"))
        return "Searching for $words"
    }

    /** Home: Glassio's home screen in front, as the TV's own Home button brings it (over whatever app is open). */
    fun home() {
        app.startActivity(android.content.Intent(app, com.glasslauncher.tv.MainActivity::class.java)
            .setAction(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
            .putExtra(com.glasslauncher.tv.HomeKeyService.EXTRA_BY_KEY, true)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    /** Guide: Live TV's guide, as the remote's Guide button opens it in Glassio. */
    fun guide() {
        app.startActivity(com.glasslauncher.tv.live.LiveHome.open(app, -1, true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * The apps for Watch: the [n] most used (time on screen, the last two weeks, from Android's usage history when
     * Glassio may read it), then Home's order. Only real apps on Home (not the inputs or Glassio's own tiles).
     */
    private fun topApps(n: Int): List<com.glasslauncher.tv.data.AppEntry> {
        val pm = app.packageManager
        val home = app.apps.ordered().filter { it.pkg != app.packageName && runCatching { pm.getApplicationInfo(it.pkg, 0) }.isSuccess }
        val usage = HashMap<String, Long>()
        if (com.glasslauncher.tv.data.AppHistory.usageAccess(app)) runCatching {
            val um = app.getSystemService(android.app.usage.UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            um.queryAndAggregateUsageStats(now - 14L * 24 * 3600_000, now).forEach { (p, st) -> usage[p] = st.totalTimeInForeground }
        }
        val byPkg = home.associateBy { it.pkg }
        return rank(home.map { it.pkg }, usage, n).mapNotNull { byPkg[it] }
    }

    /**
     * An app's icon as a PNG (null: none). [square]: its phone-style app icon, full-bleed (the page rounds it), not
     * its TV banner; an app without a usable one gets its banner.
     */
    fun icon(pkg: String, square: Boolean = false): ByteArray? {
        if (square) squareIcon(pkg)?.let { return png(it, 192) }
        val e = app.apps.ordered(includeHidden = true).firstOrNull { it.pkg == pkg } ?: return null
        val art = runBlocking { app.apps.artwork(e) } ?: return null
        return png(art.bmp.asAndroidBitmap(), 160)
    }

    /**
     * The app's own icon (as on a phone) at the highest density it ships. An adaptive icon is drawn without the
     * TV's mask, its visible part (the middle two thirds of its layers) filling the square.
     */
    private fun squareIcon(pkg: String): Bitmap? = runCatching {
        val pm = app.packageManager
        val ai = pm.getApplicationInfo(pkg, 0)
        if (ai.icon == 0) return@runCatching null
        val d = runCatching { pm.getResourcesForApplication(ai).getDrawableForDensity(ai.icon, android.util.DisplayMetrics.DENSITY_XXXHIGH, null) }.getOrNull()
            ?: pm.getApplicationIcon(ai)
        val size = 192
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        if (d is android.graphics.drawable.AdaptiveIconDrawable) {
            val o = size / 4
            listOfNotNull(d.background, d.foreground).forEach { l -> l.setBounds(-o, -o, size + o, size + o); l.draw(c) }
        } else {
            d.setBounds(0, 0, size, size); d.draw(c)
        }
        out
    }.getOrNull()

    /** The music's cover as a PNG (null: none). */
    fun art(): ByteArray? = com.glasslauncher.tv.data.NowPlaying.track.value?.art?.let { png(it, 240) }

    /** The picture of a Keep watching title that's only on the TV (one an app gave with what it played). */
    fun keepArt(key: String): ByteArray? {
        val at = kept().firstOrNull { it.key == key }?.background?.takeIf { it.startsWith("file://") } ?: return null
        return android.graphics.BitmapFactory.decodeFile(at.removePrefix("file://"))?.let { png(it, 480) }
    }

    internal companion object {
        /** [n] of [home]'s apps: the most used first ([usage]: time on screen), then the rest in Home's order. Pure. */
        fun rank(home: List<String>, usage: Map<String, Long>, n: Int): List<String> {
            val used = home.filter { (usage[it] ?: 0L) > 0L }.sortedByDescending { usage[it] }
            return (used + home.filterNot { it in used }).take(n)
        }
    }

    private fun png(b: Bitmap, size: Int): ByteArray {
        val k = size / maxOf(b.width, b.height).toFloat()
        val s = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b
        return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    internal fun appName(pkg: String) = app.apps.ordered(includeHidden = true).firstOrNull { it.pkg == pkg }?.label ?: ""

    /**
     * Glassio's home screen in front (it may be behind an app), for what opens on it: launched as Home, so it is the
     * TV's own home screen that comes up. A plain launch started a second copy in a task of its own, and a search
     * asked for could go to the copy out of sight. Not as a Home press: what was asked for stays open.
     */
    private fun homeIntent() = android.content.Intent(app, com.glasslauncher.tv.MainActivity::class.java)
        .setAction(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
        .putExtra(com.glasslauncher.tv.HomeKeyService.EXTRA_BY_KEY, false).putExtra(com.glasslauncher.tv.AskFor.EXTRA_PHONE, true)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)

    internal fun bringHome() {
        runCatching { app.startActivity(homeIntent()) }
    }
}
