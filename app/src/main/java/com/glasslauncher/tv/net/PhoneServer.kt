package com.glasslauncher.tv.net

import com.glasslauncher.tv.GlassApp
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import kotlin.concurrent.withLock

/**
 * Tiny LAN-only web page ("Manage from phone"). It only runs while the settings page is open and every
 * request must carry the one-time token embedded in the QR code. Secrets (TMDB token) are write-only.
 */
class PhoneServer(private val app: GlassApp, private val token: String) {
    private val remoteApi = PhoneRemoteApi(app)
    @Volatile private var running = false
    private var socket: ServerSocket? = null

    fun start(): Int? {
        for (port in 9090..9099) {
            try {
                val s = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port), 8) }
                socket = s; running = true
                Thread({ loop(s) }, "glass-phone-server").also { it.isDaemon = true; it.start() }
                return port
            } catch (_: Exception) { }
        }
        return null
    }

    fun stop() { running = false; runCatching { socket?.close() }; socket = null }

    private val room = java.util.concurrent.Semaphore(16)
    /** What changes something, one at a time and in the order it came (the remote's buttons too). */
    private val changes = java.util.concurrent.locks.ReentrantLock(true)
    private val uploads = java.util.concurrent.locks.ReentrantLock(true)

    private fun loop(s: ServerSocket) {
        while (running) {
            val c = try { s.accept() } catch (_: Exception) { break }
            // Each on its own: a browser opens connections ahead and says nothing on them, and a video can take minutes to
            // come up; the remote's buttons waited behind both.
            if (!room.tryAcquire()) { runCatching { c.close() }; continue }
            Thread({
                try { c.soTimeout = 15000; handle(c) } catch (_: Exception) { } finally { runCatching { c.close() }; room.release() }
            }, "glass-phone-req").apply { isDaemon = true }.start()
        }
    }

    private fun readLine(i: InputStream): String? {
        val o = ByteArrayOutputStream()
        while (o.size() < 8192) {
            val b = i.read()
            if (b < 0) return if (o.size() == 0) null else o.toString("UTF-8")
            if (b == '\n'.code) return o.toString("UTF-8").trimEnd('\r')
            o.write(b)
        }
        return null
    }

    private fun query(q: String, key: String) = q.split('&').firstOrNull { it.startsWith("$key=") }
        ?.substringAfter('=')?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }.orEmpty()

    private fun handle(c: Socket) {
        val input = c.getInputStream()
        val req = readLine(input) ?: return
        val parts = req.split(' ')
        if (parts.size < 2) return
        val method = parts[0].uppercase(); val target = parts[1]
        var len = 0
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0 && line.substring(0, idx).trim().equals("content-length", true)) len = line.substring(idx + 1).trim().toIntOrNull() ?: 0
        }
        val path = target.substringBefore('?'); val q = target.substringAfter('?', "")
        // A shared design's page (its QR code): no code needed, it only shows a design's colors and code.
        if (method == "GET" && path == "/design") { respond(c, 200, "text/html", com.glasslauncher.tv.live.LiveDesigns.page(query(q, "d"), query(q, "n"))); return }
        if (!MessageDigest.isEqual(query(q, "t").toByteArray(), token.toByteArray())) { respond(c, 403, "text/plain", "Forbidden"); return }
        if (method == "GET" && path == "/") { respond(c, 200, "text/html", PAGE); return }
        if (method == "GET" && path == "/api/state") { respond(c, 200, "application/json", state().toString()); return }
        // The Remote and Watch tabs.
        if (method == "GET" && path == "/api/remote") { respond(c, 200, "application/json", remoteApi.remote().toString()); return }
        if (method == "GET" && path == "/api/watch") { respond(c, 200, "application/json", remoteApi.watch().toString()); return }
        if (method == "GET" && (path == "/api/app/icon" || path == "/api/now/art" || path == "/api/keep/art")) {
            val png = runCatching { if (path == "/api/now/art") remoteApi.art() else if (path == "/api/keep/art") remoteApi.keepArt(query(q, "key")) else remoteApi.icon(java.net.URLDecoder.decode(query(q, "pkg"), "UTF-8"), square = query(q, "shape") == "square") }.getOrNull()
            if (png == null) respond(c, 404, "text/plain", "None") else respondBytes(c, "image/png", png)
            return
        }
        // The calendar (Settings › System › Calendar on the phone page): the feed a phone subscribes to, or one show's file.
        if (method == "GET" && (path == "/api/live/calendar.ics" || path == "/api/live/event.ics")) {
            val ics = runCatching {
                check(app.settings.phoneCalendar) { "Calendar on the phone page is off: Settings › Remote and devices › Phone remote" }
                val items = if (path == "/api/live/calendar.ics") com.glasslauncher.tv.live.LivePhone.calendar(app)
                else listOf(com.glasslauncher.tv.live.LivePhone.calendarItem(app, query(q, "id").toIntOrNull() ?: -1,
                    query(q, "start").toLongOrNull() ?: 0, query(q, "end").toLongOrNull() ?: 0, query(q, "title").take(200)))
                com.glasslauncher.tv.data.IcsWriter.calendar("Glassio", items, System.currentTimeMillis(), 15)
            }
            ics.fold({
                val file = if (path == "/api/live/event.ics") "Content-Disposition: attachment; filename=\"glassio-show.ics\"\r\n"
                else "Content-Disposition: inline; filename=\"glassio.ics\"\r\n"
                respond(c, 200, "text/calendar", it, file)
            }, { respond(c, 400, "text/plain", it.message ?: "Failed") })
            return
        }
        // Live TV (Settings › System › Live TV on the phone page): reading it, blocking (the guide).
        if (method == "GET" && path.startsWith("/api/live/")) {
            val body = runCatching {
                check(app.settings.phoneLive) { "Live TV on the phone page is off: Settings › Remote and devices › Phone remote" }
                when (path) {
                    "/api/live/channels" -> com.glasslauncher.tv.live.LivePhone.channels(app, query(q, "q")).toString()
                    "/api/live/find" -> JSONObject().put("airings", com.glasslauncher.tv.live.LivePhone.find(app, query(q, "q"))).toString()
                    "/api/live/schedule" -> JSONObject().put("items", com.glasslauncher.tv.live.LivePhone.schedule(app)).toString()
                    "/api/live/recordings" -> JSONObject().put("items", com.glasslauncher.tv.live.LivePhone.recordings(app)).toString()
                    else -> error("Not found")
                }
            }
            respond(c, 200, "application/json", body.getOrElse { err(it.message ?: "Failed") })
            return
        }
        if (method != "POST") { respond(c, 404, "text/plain", "Not found"); return }
        if (path == "/api/bg/upload") {
            // Straight to the backgrounds folder, never held in memory (videos can be hundreds of MB).
            val msg = runCatching { uploads.withLock { bgUpload(query(q, "name"), query(q, "use") == "1", input, len) } }
            respond(c, 200, "application/json", msg.fold({ JSONObject().put("ok", true).put("message", it).toString() }, { err(it.message ?: "Upload failed") }))
            return
        }
        if (path == "/api/backup/make" || path == "/api/backup/restore") { backup(c, path, input, len); return }
        val max = if (path == "/api/icon/upload") 8 * 1024 * 1024 else 64 * 1024
        if (len !in 0..max) { respond(c, 400, "application/json", err("Too large")); return }
        val body = ByteArray(len)
        var read = 0
        while (read < len) { val n = input.read(body, read, len - read); if (n < 0) break; read += n }
        try {
            val msg = if (path == "/api/icon/upload") {
                changes.withLock { icon(query(q, "pkg"), body.copyOf(read)) }
            } else {
                val j = runCatching { JSONObject(String(body, 0, read, Charsets.UTF_8)) }.getOrDefault(JSONObject())
                changes.withLock { post(path, j) }
            }
            respond(c, 200, "application/json", JSONObject().put("ok", true).put("message", msg).toString())
        } catch (e: Exception) {
            respond(c, 200, "application/json", err(e.message ?: "Failed"))
        }
    }

    /**
     * The backup (Backup): made here and handed to the phone (also saved in the TV's Downloads), or one from the phone
     * restored, then Glassio restarts. The code comes in the body, never in the address.
     */
    private fun backup(c: Socket, path: String, input: InputStream, len: Int) {
        if (len !in 1..(24 * 1024 * 1024)) { respond(c, 400, "application/json", err("Too large")); return }
        val body = ByteArray(len)
        var read = 0
        while (read < len) { val n = input.read(body, read, len - read); if (n < 0) break; read += n }
        val j = runCatching { JSONObject(String(body, 0, read, Charsets.UTF_8)) }.getOrDefault(JSONObject())
        val code = j.optString("code")
        val b = com.glasslauncher.tv.data.Backup
        try {
            if (path == "/api/backup/make") {
                val file = b.make(app, code)
                runCatching { b.saveToDownloads(app, file) }
                respond(c, 200, "application/json", JSONObject().put("ok", true).put("message", "Backup made").put("name", b.NAME)
                    .put("file", String(file, Charsets.UTF_8)).toString())
            } else {
                val file = j.optString("file").toByteArray(Charsets.UTF_8)
                require(b.madeAt(file) > 0) { "That file isn't a Glassio Yahsun backup" }
                val r = changes.withLock { b.restore(app, file, code) }
                runCatching { b.incomingFile(app).apply { parentFile?.mkdirs() }.writeBytes(file) }
                respond(c, 200, "application/json", JSONObject().put("ok", true)
                    .put("message", "Restored ${r.settings} settings and ${r.files} files. Glassio restarts on the TV").toString())
                // After the answer is out: Glassio starts again with what was restored.
                Thread({ Thread.sleep(1500); android.os.Handler(android.os.Looper.getMainLooper()).post { b.restart(app) } }, "glass-restore").start()
            }
        } catch (e: Exception) {
            respond(c, 200, "application/json", err(e.message ?: "Failed"))
        }
    }

    private fun icon(pkg: String, bytes: ByteArray): String {
        require(pkg.isNotBlank()) { "Missing app" }
        app.icons.setFromBytes(pkg, bytes)
        return "Icon updated"
    }

    private val bg = com.glasslauncher.tv.ui.CustomBackground
    @Volatile private var downloading = ""

    /** A safe file name in the backgrounds folder, with an extension Glassio can show. */
    private fun bgFile(raw: String, fallbackExt: String = ""): java.io.File {
        var name = raw.substringAfterLast('/').substringBefore('?').replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(80)
        var ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in bg.exts && ext !in bg.videoExts) { ext = fallbackExt; name = (name.ifBlank { "background" }.substringBeforeLast('.')) + "." + ext }
        require(ext in bg.exts || ext in bg.videoExts) { "Use a picture (jpg, png, webp) or a video (mp4, mkv, webm, mov)" }
        if (name.startsWith(".")) name = "background$name"
        return java.io.File(bg.folder(app), name)
    }

    private fun useFile(f: java.io.File) {
        if (f.extension.lowercase() in bg.videoExts) { app.settings.bgVideo = f.absolutePath; app.settings.bgMode = "video" }
        else { app.settings.bgImage = f.absolutePath; app.settings.bgMode = "image" }
    }

    private fun bgUpload(name: String, use: Boolean, input: InputStream, len: Int): String {
        val f = bgFile(name)
        val video = f.extension.lowercase() in bg.videoExts
        require(len > 0) { "Empty file" }
        require(len <= (if (video) 1500 else 40) * 1024 * 1024) { if (video) "Videos up to 1.5 GB" else "Pictures up to 40 MB" }
        require(len + 200L * 1024 * 1024 < (f.parentFile?.usableSpace ?: Long.MAX_VALUE)) { "Not enough space on the TV" }
        val part = java.io.File(f.parentFile, f.name + ".part")
        var left = len.toLong()
        part.outputStream().buffered(256 * 1024).use { o ->
            val buf = ByteArray(256 * 1024)
            while (left > 0) { val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; o.write(buf, 0, n); left -= n }
        }
        if (left > 0) { part.delete(); error("The upload stopped before the end") }
        f.delete(); check(part.renameTo(f)) { "Couldn't save the file" }
        if (use) useFile(f)
        return "Saved ${f.name} on the TV" + if (use) " and set as the background" else ""
    }

    /** Downloads a picture or video link into the backgrounds folder (in the background), then uses it. */
    private fun bgDownload(url: String, use: Boolean): String {
        require(url.startsWith("http")) { "The link must start with http" }
        check(downloading.isEmpty()) { "Already downloading $downloading" }
        val guess = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        val first = runCatching { bgFile(url) }.getOrNull()
        downloading = first?.name ?: "the link"
        Thread({
            try {
                var c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 30000; c.instanceFollowRedirects = true
                val type = c.contentType.orEmpty().lowercase()
                val ext = when { guess in bg.exts || guess in bg.videoExts -> guess; "png" in type -> "png"; "webp" in type -> "webp"; "image" in type -> "jpg"
                    "webm" in type -> "webm"; "matroska" in type -> "mkv"; "quicktime" in type -> "mov"; "video" in type -> "mp4"; else -> "" }
                val f = first ?: bgFile("background-" + System.currentTimeMillis() / 1000, ext)
                downloading = f.name
                val part = java.io.File(f.parentFile, f.name + ".part")
                check(c.responseCode in 200..299) { "HTTP ${c.responseCode}" }
                // Not bigger than an upload may be, and never filling the TV (a link to a huge file filled it).
                val video = f.extension.lowercase() in bg.videoExts
                val cap = (if (video) 1500L else 40L) * 1024 * 1024
                val free = f.parentFile?.usableSpace ?: Long.MAX_VALUE
                val size = c.contentLengthLong
                check(size <= cap) { if (video) "Videos up to 1.5 GB" else "Pictures up to 40 MB" }
                check(size < 0 || size + 200L * 1024 * 1024 < free) { "Not enough space on the TV" }
                try {
                    c.inputStream.use { i -> part.outputStream().buffered(256 * 1024).use { o ->
                        val buf = ByteArray(256 * 1024); var total = 0L
                        while (true) {
                            val n = i.read(buf); if (n < 0) break
                            total += n
                            check(total <= cap) { if (video) "Videos up to 1.5 GB" else "Pictures up to 40 MB" }
                            check(total + 200L * 1024 * 1024 < free) { "Not enough space on the TV" }
                            o.write(buf, 0, n)
                        }
                    } }
                } catch (e: Exception) { part.delete(); throw e }
                f.delete(); part.renameTo(f)
                if (use) useFile(f)
                lastDownload = "Downloaded ${f.name}" + if (use) " and set as the background" else ""
            } catch (e: Exception) {
                lastDownload = "Download failed: ${e.message}"
            } finally { downloading = "" }
        }, "glass-bg-download").apply { isDaemon = true; start() }
        return "Downloading to the TV… (this page shows when it's done)"
    }
    @Volatile private var lastDownload = ""

    /** The remote's buttons, to the TV's own key codes (pressed through the TV's debugging connection, LocalShell). */
    private val KEYS = mapOf(
        "up" to "DPAD_UP", "down" to "DPAD_DOWN", "left" to "DPAD_LEFT", "right" to "DPAD_RIGHT", "ok" to "DPAD_CENTER",
        "back" to "BACK", "home" to "HOME", "menu" to "MENU", "playpause" to "MEDIA_PLAY_PAUSE", "rew" to "MEDIA_REWIND",
        "ff" to "MEDIA_FAST_FORWARD", "volup" to "VOLUME_UP", "voldown" to "VOLUME_DOWN", "mute" to "VOLUME_MUTE",
        "chup" to "CHANNEL_UP", "chdown" to "CHANNEL_DOWN", "info" to "INFO",
        "power" to "POWER", "prev" to "MEDIA_PREVIOUS", "next" to "MEDIA_NEXT", "captions" to "CAPTIONS", "guide" to "GUIDE",
    )

    /** A command on the TV's shell; the TV asks once to allow USB debugging for Glassio (Always allow). */
    private fun shell(cmd: String) {
        com.glasslauncher.tv.data.LocalShell.run(app, cmd)
            .getOrElse { error("Allow TV access (ADB) for Glassio first: Settings › Accounts and system › Home button and TV access") }
    }

    private fun post(path: String, j: JSONObject): String = when (path) {
        // The phone remote: a button, typed text, Live TV's search, an app opened or moved on Home.
        "/api/profile" -> remoteApi.profile(j.optString("id"))
        "/api/cw/open" -> remoteApi.open(j.optString("key"))
        "/api/ask" -> remoteApi.ask(j.optString("q"))
        // Home: Glassio's own home, as the remote's Home button opens it (a Home press sent through the TV's debugging
        // connection goes past Glassio, to Google TV's home).
        "/api/key" -> { if (j.optString("key") == "home") remoteApi.home() else if (j.optString("key") == "guide") remoteApi.guide() else shell("input keyevent KEYCODE_" + (KEYS[j.optString("key")] ?: error("Unknown button"))); "" }
        "/api/text" -> {
            // Only what the TV's keyboard types plainly (letters, digits, simple punctuation); a space as %s.
            // As typed: a space in front too (adding a word to what's there).
            val t = j.optString("text").take(200).filter { it.isLetterOrDigit() || it in " .,-_@:/?!'" }
            require(t.isNotBlank()) { "Nothing to type" }
            shell("input text '" + t.replace("'", "'\\''").replace(" ", "%s") + "'")
            "Typed"
        }
        // Live TV: watch a channel on the TV, set or cancel a reminder or a recording, play or delete a recording.
        "/api/live/watch", "/api/live/set", "/api/live/cancel", "/api/live/play", "/api/live/delete" -> {
            check(app.settings.phoneLive) { "Live TV on the phone page is off: Settings › Remote and devices › Phone remote" }
            when (path) {
                "/api/live/watch" -> com.glasslauncher.tv.live.LivePhone.watch(app, j.optInt("id", -1))
                "/api/live/set" -> com.glasslauncher.tv.live.LivePhone.set(app, j.optBoolean("record"), j.optInt("id", -1),
                    j.optLong("start"), j.optLong("end"), j.optString("title").take(200))
                "/api/live/cancel" -> com.glasslauncher.tv.live.LivePhone.cancel(app, j.optString("key"))
                "/api/live/play" -> com.glasslauncher.tv.live.LivePhone.play(app, j.optString("id"))
                else -> com.glasslauncher.tv.live.LivePhone.delete(app, j.optString("id"))
            }
        }
        // A Live TV design by its code (shared from another TV, or a community one).
        "/api/design" -> com.glasslauncher.tv.live.LiveDesigns.apply(app, j.optString("code"))
        "/api/search" -> {
            val words = j.optString("q").trim().take(100)
            require(words.isNotEmpty()) { "Type what to look for" }
            app.startActivity(com.glasslauncher.tv.live.LiveHome.search(app, words))
            "Searching Live TV for “$words”"
        }
        "/api/app/open" -> {
            val e = app.apps.ordered(includeHidden = true).firstOrNull { it.pkg == j.optString("pkg") } ?: error("No such app")
            check(app.apps.open(app, e)) { "${e.label} can't be opened" }; "Opened ${e.label}"
        }
        // Home Assistant 2.0: tune {"channel": 622 | "Sky Sports News"}, pause, play, stop, notify {"title","message","seconds"}.
        "/api/ha/tune", "/api/ha/pause", "/api/ha/play", "/api/ha/stop", "/api/ha/notify" -> {
            check(app.settings.haControl) { "Control from Home Assistant is off: Settings › Remote and devices › Home Assistant" }
            when (path) {
                "/api/ha/tune" -> com.glasslauncher.tv.live.LivePhone.tune(app, j.optString("channel").take(80))
                "/api/ha/pause" -> { shell("input keyevent KEYCODE_MEDIA_PAUSE"); "Paused" }
                "/api/ha/play" -> { shell("input keyevent KEYCODE_MEDIA_PLAY"); "Playing" }
                "/api/ha/stop" -> { shell("input keyevent KEYCODE_MEDIA_STOP"); "Stopped" }
                else -> {
                    val title = j.optString("title").trim().take(80)
                    val message = j.optString("message").trim().take(300)
                    require(title.isNotEmpty() || message.isNotEmpty()) { "Send a title or a message" }
                    // Its picture (a link, or a place on Home Assistant: /api/image_proxy/…), Settings › Pictures in alerts.
                    val image = j.optString("image").trim().takeIf { app.settings.haAlertPictures && HaPicture.where(app.settings.haBase, it) != null }.orEmpty()
                    com.glasslauncher.tv.CameraActivity.notice(app, title, message, j.optInt("seconds", 8), image)
                    "Shown on the TV"
                }
            }
        }
        // Home Assistant: a camera over whatever is on (a doorbell). {"image": snapshot link, "title", "seconds"}.
        "/api/ha/camera" -> {
            val image = j.optString("image").trim()
            require(HaPicture.where(app.settings.haBase, image) != null) { "Send the camera's picture link as image" }
            com.glasslauncher.tv.CameraActivity.show(app, image, j.optString("title", "Doorbell"), j.optInt("seconds", 20))
            "Showing the camera"
        }
        "/api/app/move" -> { app.apps.move(j.optString("pkg"), if (j.optInt("dir") < 0) -1 else 1); "Moved" }
        "/api/bg/mode" -> {
            val m = j.optString("mode")
            require(m in listOf("carousel", "image", "video", "aerial")) { "Unknown mode" }
            require(m != "image" || app.settings.bgImage.isNotBlank()) { "Add a picture first" }
            require(m != "video" || app.settings.bgVideo.isNotBlank()) { "Add a video first" }
            app.settings.bgMode = m; "Background changed"
        }
        "/api/bg/link" -> {
            val u = j.optString("url").trim()
            require(u.startsWith("http")) { "The link must start with http" }
            if (j.optString("kind") == "video") { app.settings.bgVideo = u; app.settings.bgMode = "video"; "Video link set as the background" }
            else { app.settings.bgImage = u; app.settings.bgMode = "image"; "Picture link set as the background" }
        }
        "/api/bg/download" -> bgDownload(j.optString("url").trim(), j.optBoolean("use", true))
        "/api/bg/use" -> { val f = java.io.File(bg.folder(app), j.optString("name").substringAfterLast('/')); require(f.isFile) { "Not found" }; useFile(f); "Background changed" }
        "/api/bg/delete" -> {
            val f = java.io.File(bg.folder(app), j.optString("name").substringAfterLast('/')); require(f.isFile) { "Not found" }
            val st = app.settings
            if (st.bgImage == f.absolutePath) { st.bgImage = ""; if (st.bgMode == "image") st.bgMode = "carousel" }
            if (st.bgVideo == f.absolutePath) { st.bgVideo = ""; if (st.bgMode == "video") st.bgMode = "carousel" }
            f.delete(); "Deleted"
        }
        "/api/addon/add" -> runBlocking { app.catalogs.addAddon(j.optString("url")) }
        "/api/addon/remove" -> runBlocking { app.catalogs.removeAddon(j.optString("url")) }
        "/api/icon/url" -> { app.icons.setFromUrl(j.optString("pkg"), j.optString("url").trim()); "Icon updated" }
        "/api/icon/reset" -> { app.icons.reset(j.optString("pkg")); "Icon reset" }
        "/api/live/signin" -> com.glasslauncher.tv.live.LiveHome.signIn(app, j.optString("kind"), j.optString("server").trim(), j.optString("user").trim(), j.optString("pass").trim())
        "/api/tmdb" -> {
            val t = j.optString("token").trim()
            require(!com.glasslauncher.tv.data.Tmdb.looksLikeApiKey(t)) { "That's the API Key. Paste the API Read Access Token (the long one, starting eyJ...)" }
            if (t.isNotBlank()) require(com.glasslauncher.tv.data.Tmdb.verify(t) != false) { "TMDB refused this token. Copy the API Read Access Token again" }
            app.settings.tmdbToken = t; app.catalogs.clearEnrichment()
            if (t.isBlank()) "TMDB token removed" else "TMDB token saved and working"
        }
        // Backup to WebDAV: the folder, the username and the password (write-only), or a backup now with the weekly code.
        "/api/dav" -> {
            val url = j.optString("url").trim()
            require(url.isEmpty() || url.startsWith("http://") || url.startsWith("https://")) { "The folder's address starts with https://" }
            app.settings.davUrl = url
            app.settings.davUser = j.optString("user").trim()
            if (j.has("pass") && j.optString("pass").isNotEmpty()) app.settings.davPass = j.optString("pass")
            if (url.isEmpty()) { app.settings.davUser = ""; app.settings.davPass = "" }
            if (url.isEmpty()) "Backup to WebDAV off" else "WebDAV folder saved"
        }
        "/api/dav/now" -> {
            val code = app.settings.backupAutoCode
            require(code.isNotEmpty()) { "Turn on the weekly backup first (Settings › Accounts and system › Back up and restore): it has the code" }
            "Backed up: " + com.glasslauncher.tv.data.WebDav.backUp(app, code)
        }
        "/api/ha/doorbell" -> {
            val u = j.optString("url").trim(); val t = j.optString("token").trim()
            require(u.startsWith("http")) { "The link starts with http:// or https://" }
            app.settings.haUrl = u
            if (t.isNotBlank()) app.settings.haToken = t
            HaWatch.restart()
            "Saved. Now pick the doorbell sensor on the TV: Settings › Remote and devices › Cameras"
        }
        "/api/ha" -> { app.settings.haWebhook = j.optString("url"); app.settings.haOnLaunch = app.settings.haWebhook.startsWith("http"); "Home Assistant webhook saved" }
        "/api/cal/add" -> {
            val u = j.optString("url").trim()
            require(Regex("^(https?|webcals?)://.+", RegexOption.IGNORE_CASE).matches(u)) { "The link starts with https:// or webcal://" }
            app.settings.calLinks = app.settings.calLinks + u; "Calendar added: its next events show on Home"
        }
        "/api/cal/remove" -> {
            val l = app.settings.calLinks; val i = j.optInt("i", -1)
            require(i in l.indices) { "Not found" }
            app.settings.calLinks = l.filterIndexed { k, _ -> k != i }; "Calendar removed"
        }
        "/api/hastate" -> {
            val st = app.settings
            val url = j.optString("url").trim().trimEnd('/'); val token = j.optString("token").trim()
            require(url.isBlank() || url.startsWith("http")) { "The address starts with http:// or https://" }
            if (url.isNotBlank()) st.haUrl = url
            if (token.isNotBlank()) st.haToken = token
            // Checked straight away: a wrong address or token says so here, not as an empty row on the TV.
            val n = com.glasslauncher.tv.data.HomeWidgets.all(st.haBase, st.haToken).size
            "Home Assistant works: $n entities. Choose which show on Home in Settings › Home › At a glance"
        }
        "/api/report" -> com.glasslauncher.tv.data.ProblemReport.build(app, app.updater.current)
        "/api/aerial/add" -> {
            val u = j.optString("url").trim()
            require(u.startsWith("http")) { "The link must start with http" }
            app.settings.aerialUrls = (app.settings.aerialUrls + u).distinct(); "Video link added"
        }
        "/api/aerial/remove" -> { app.settings.aerialUrls = app.settings.aerialUrls - j.optString("url"); "Removed" }
        "/api/restore" -> {
            error("Restore a backup with its code: Backup on this page")
        }
        "/api/nuvio/server" -> {
            val nv = app.library.nuvio
            nv.setServer(j.optString("url"), j.optString("key"), j.optString("login"))
            app.library.nuvioList.value = emptyList()
            if (nv.custom) "Nuvio server set to ${runCatching { java.net.URI(nv.server).host }.getOrNull() ?: nv.server}. Now sign in" else "Back on the official Nuvio server"
        }
        "/api/nuvio/login" -> {
            val nv = app.library.nuvio
            if (nv.signInWithPassword(j.optString("email"), j.optString("password"))) {
                app.settings.libraryNuvio = true
                Thread { runCatching { app.library.refreshNuvio(); app.cw.pollNow() } }.start()
                "Nuvio account connected" + (nv.email.takeIf { it.isNotBlank() }?.let { " as $it" } ?: "")
            } else error("Nuvio: ${nv.lastError}")
        }
        "/api/simkl/client" -> { app.cw.simkl.clientId = j.optString("id").trim(); "Simkl client ID saved. The sign-in code shows on the TV now (or: Settings › Accounts and system › Accounts › Connect Simkl)" }
        "/api/camera/add" -> {
            val name = j.optString("name").trim().replace("|", " ").ifBlank { "Camera" }; val url = j.optString("url").trim()
            require(url.startsWith("rtsp://") || url.startsWith("http")) { "Use an rtsp:// or http(s):// link" }
            app.settings.cameras = app.settings.cameras + "$name|$url"; "Camera added"
        }
        "/api/camera/rename" -> {
            val i = j.optInt("i", -1); val name = j.optString("name").trim().replace("|", " ")
            require(name.isNotBlank()) { "Type a name" }
            app.settings.cameras = app.settings.cameras.mapIndexed { k, l -> if (k == i) name + "|" + l.substringAfter('|') else l }; "Camera renamed"
        }
        "/api/camera/remove" -> { val i = j.optInt("i", -1); app.settings.cameras = app.settings.cameras.filterIndexed { k, _ -> k != i }; "Camera removed" }
        else -> error("Unknown action")
    }

    private fun state(): JSONObject {
        val addons = JSONArray()
        app.catalogs.addons.sorted().forEach { addons.put(JSONObject().put("url", it).put("name", app.catalogs.addonName(it)).put("host", runCatching { java.net.URI(it).host }.getOrNull() ?: "")) }
        app.catalogs.accountOnly().forEach { addons.put(JSONObject().put("url", it).put("name", app.catalogs.addonName(it)).put("host", runCatching { java.net.URI(it).host }.getOrNull() ?: "").put("account", true).put("from", app.catalogs.accountOf(it))) }
        val apps = JSONArray()
        app.apps.ordered(includeHidden = true).forEach {
            apps.put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("custom", app.icons.fileFor(it.pkg).exists()))
        }
        val aerial = JSONArray(); app.settings.aerialUrls.forEach { aerial.put(it) }
        // The calendars by their site only: their links are secret addresses.
        val cals = JSONArray(); app.settings.calLinks.forEach { cals.put(runCatching { java.net.URI(it.replaceFirst(Regex("^webcals?://"), "https://")).host }.getOrNull() ?: "calendar") }
        val st = app.settings
        val files = JSONArray()
        (bg.files(app, false) + bg.files(app, true)).forEach { f ->
            files.put(JSONObject().put("name", f.name).put("video", f.extension.lowercase() in bg.videoExts).put("mb", (f.length() / 1024 / 1024).toInt())
                .put("used", f.absolutePath == st.bgImage || f.absolutePath == st.bgVideo))
        }
        fun shown(v: String) = if (v.startsWith("http")) v else v.substringAfterLast('/')
        val back = JSONObject().put("mode", st.bgMode).put("image", shown(st.bgImage)).put("video", shown(st.bgVideo)).put("files", files)
            .put("downloading", downloading).put("last", lastDownload)
        val cams = JSONArray()
        st.cameras.forEach { l -> cams.put(JSONObject().put("name", l.substringBefore('|')).put("host", runCatching { java.net.URI(l.substringAfter('|')).host }.getOrNull() ?: "")) }
        val acc = JSONObject().put("nuvio", app.cw.nuvio?.connected == true).put("stremio", app.library.stremio.connected)
            .put("trakt", app.cw.trakt.connected).put("simkl", app.cw.simkl.connected)
        val nv = app.library.nuvio
        val nuvioServer = JSONObject().put("custom", nv.custom).put("host", if (nv.custom) runCatching { java.net.URI(nv.server).host }.getOrNull() ?: nv.server else "")
            .put("login", if (nv.custom) nv.loginPage else "")
        return JSONObject().put("addons", addons).put("bg", back).put("apps", apps).put("aerial", aerial).put("cams", cams).put("accounts", acc).put("nuvioServer", nuvioServer)
            .put("tmdb", app.settings.tmdbToken.isNotBlank()).put("tmdbShared", com.glasslauncher.tv.BuildConfig.TMDB_READ_TOKEN.isNotBlank()).put("ha", app.settings.haWebhook.isNotBlank())
            .put("cals", cals).put("haBase", app.settings.haBase).put("haToken", app.settings.haToken.isNotBlank())
            .put("live", app.settings.phoneLive).put("calendar", app.settings.phoneCalendar)
            .put("dav", runCatching { java.net.URI(app.settings.davUrl).host }.getOrNull().orEmpty()).put("davUser", app.settings.davUser)
            .put("davPass", app.settings.davPass.isNotEmpty()).put("davLast", app.settings.davLast)
    }

    private fun err(m: String) = JSONObject().put("ok", false).put("error", m).toString()

    /** A picture (an app's icon, the music's cover): cached a day by the phone. */
    private fun respondBytes(c: Socket, type: String, bytes: ByteArray) {
        val head = "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nCache-Control: private, max-age=86400\r\n" +
            "X-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n"
        val out = c.getOutputStream()
        out.write(head.toByteArray(Charsets.UTF_8)); out.write(bytes); out.flush()
    }

    private fun respond(c: Socket, code: Int, type: String, body: String, extra: String = "") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; else -> "Not Found" }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" + extra +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n"
        val out = c.getOutputStream()
        out.write(head.toByteArray(Charsets.UTF_8)); out.write(bytes); out.flush()
    }

    internal companion object {
        /** The phone page. Its script's strings in single quotes: no apostrophes in them (’ instead), or none of it runs. */
        const val PAGE = """<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Glassio</title><style>
body{margin:0;background:#0b0b0d;color:#fff;font:16px/1.5 -apple-system,Roboto,Segoe UI,sans-serif}
main{max-width:620px;margin:0 auto;padding:22px 16px 60px}h1{font-size:26px;margin:6px 0 0}h2{font-size:13px;letter-spacing:.12em;color:#b3b3b8;margin:30px 0 8px;text-transform:uppercase}
p{color:#b3b3b8;margin:4px 0 12px}input[type=text],input[type=password],textarea{width:100%;box-sizing:border-box;background:#1c1c1f;color:#fff;border:1px solid #2a2a2f;border-radius:12px;padding:12px;font:15px monospace}
button{background:#fff;color:#0b0b0d;border:0;border-radius:12px;padding:11px 16px;font-size:15px;font-weight:600;margin-top:8px}
button.s{background:#2a2a2f;color:#fff;padding:8px 12px;font-size:13px;margin:0 4px 0 0}button.d{background:#3a1f2b;color:#ff8f9b}
#msg{position:sticky;top:0;padding:10px 0;min-height:1.4em;font-weight:600}.ok{color:#6ee7b7}.bad{color:#ff8f9b}
.card{background:#1c1c1f;border-radius:14px;padding:12px 14px;margin-bottom:8px}.card b{display:block}.card small{color:#8a8a90;word-break:break-all}
.row{display:flex;gap:6px;flex-wrap:wrap;margin-top:8px}
.pad{display:grid;grid-template-columns:repeat(3,72px);gap:8px;justify-content:center;margin:6px 0 4px}.pad button{height:64px;margin:0;font-size:20px}.pad .okb{border-radius:50%}.tag{font-size:11px;background:#2a2150;color:#c8bdff;border-radius:6px;padding:1px 6px;margin-left:6px}

:root{--fg:#fff;--fg2:rgba(255,255,255,.62);--glass:rgba(255,255,255,.11);--glass2:rgba(255,255,255,.18);--rim:rgba(255,255,255,.14);--sel:#fff;--selfg:#111114;--pill:#e9e9ee;--pillfg:#111114}
body.light{--fg:#111114;--fg2:rgba(17,17,20,.58);--glass:rgba(255,255,255,.62);--glass2:rgba(255,255,255,.85);--rim:rgba(0,0,0,.08);--sel:#111114;--selfg:#fff;--pill:#111114;--pillfg:#fff}
html{background:#141418;overflow-x:hidden}body{min-height:100vh;overflow-x:hidden;color:var(--fg);-webkit-tap-highlight-color:transparent;
background:radial-gradient(120% 60% at 15% 10%,#4a3a3c 0%,transparent 60%),radial-gradient(90% 60% at 90% 45%,#3b4256 0%,transparent 65%),radial-gradient(100% 70% at 30% 100%,#4b4f66 0%,transparent 60%),#1d1d24;background-attachment:fixed}
body.light{background:radial-gradient(120% 60% at 15% 10%,#f3e6e2 0%,transparent 60%),radial-gradient(90% 60% at 90% 45%,#dfe4f2 0%,transparent 65%),#f2f2f5;background-attachment:fixed}
.tab.hide,.hide{display:none!important}
.rt{max-width:460px;margin:0 auto;padding:max(14px,env(safe-area-inset-top)) 16px 120px;user-select:none;-webkit-user-select:none}
.g{background:var(--glass);border:1px solid var(--rim);-webkit-backdrop-filter:blur(24px) saturate(1.4);backdrop-filter:blur(24px) saturate(1.4)}
.top{display:flex;gap:10px;align-items:center;margin:6px 0 16px}
.seg{display:flex;flex:1;min-width:0;overflow-x:auto;border-radius:999px;padding:4px;gap:2px;scrollbar-width:none}.seg::-webkit-scrollbar{display:none}
.seg button{flex:0 0 auto;margin:0;background:transparent;color:var(--fg);font-weight:600;padding:9px 16px;border-radius:999px;font-size:16px}
.seg button.on{background:var(--glass2);box-shadow:0 1px 6px rgba(0,0,0,.18)}
.cb{width:48px;height:48px;flex:0 0 48px;border-radius:50%;margin:0;padding:0;display:grid;place-items:center;background:var(--glass);color:var(--fg);border:1px solid var(--rim);-webkit-backdrop-filter:blur(24px);backdrop-filter:blur(24px)}
.cb svg{width:22px;height:22px}.cb:active,.rk:active{transform:scale(.94);background:var(--glass2)}
.now{display:flex;gap:14px;align-items:center;padding:4px 2px}.now img{width:66px;height:92px;border-radius:10px;object-fit:cover;background:var(--glass);box-shadow:0 4px 14px rgba(0,0,0,.3)}
.now img.sq{height:66px}.now .t{flex:1;min-width:0}.now b{display:block;font-size:24px;line-height:1.15;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.now span{color:var(--fg2);font-size:16px}
.bar{height:5px;border-radius:3px;background:var(--glass2);margin:16px 2px 6px;overflow:hidden}.bar i{display:block;height:100%;background:var(--fg);border-radius:3px}
.bl{display:flex;justify-content:space-between;color:var(--fg2);font-size:14px;margin:0 2px}
.tr{display:flex;justify-content:space-between;margin:16px 0}.tr .cb{width:58px;height:58px;flex-basis:58px}.tr svg{width:24px;height:24px}
.padz{position:relative;height:min(330px,40vh);border-radius:30px;margin:6px 0 14px;touch-action:none;overflow:hidden}
.padz .ch{position:absolute;color:var(--fg2);width:22px;height:22px}.padz .c{position:absolute;left:50%;top:50%;width:122px;height:122px;margin:-61px 0 0 -61px;border-radius:50%;border:1.5px solid var(--rim)}
.padz.hit{background:var(--glass2)}.dot{position:absolute;width:56px;height:56px;margin:-28px 0 0 -28px;border-radius:50%;background:rgba(255,255,255,.22);pointer-events:none;transition:opacity .25s}
.bot{display:flex;gap:10px;align-items:center}.bot .cb{width:56px;height:56px;flex-basis:56px}
.vol{flex:1;min-width:0;display:flex;align-items:center;justify-content:space-between;height:56px;border-radius:999px;padding:0 4px}
.vol button{margin:0;background:transparent;color:var(--fg);width:44px;height:44px;flex:0 0 44px;border-radius:50%;padding:0;font-size:26px;font-weight:400}.vol button:active{background:var(--glass2)}.vol span{display:flex;gap:5px;min-width:0;align-items:center;font-size:18px;color:var(--fg)}
.ask{display:flex;width:100%;align-items:center;justify-content:center;gap:10px;margin:16px 0 0;height:62px;border-radius:999px;background:var(--pill);color:var(--pillfg);font-size:20px;font-weight:600;box-shadow:0 8px 24px rgba(0,0,0,.25)}.ask svg{width:22px;height:22px}
h1.big{font-size:38px;margin:10px 2px 18px;letter-spacing:-.02em}h3{font-size:22px;margin:22px 2px 12px}h3 span{color:var(--fg2);font-weight:600}
.hs{display:flex;gap:14px;overflow-x:auto;scroll-snap-type:x mandatory;scroll-padding:0 16px;margin:0 -16px;padding:0 16px 4px;scrollbar-width:none}.hs::-webkit-scrollbar{display:none}
.po{flex:0 0 172px;width:172px;min-width:0;scroll-snap-align:start}.po img{width:172px;height:258px;border-radius:14px;object-fit:cover;background:var(--glass);box-shadow:0 6px 18px rgba(0,0,0,.3);display:block}
.po b{display:block;margin-top:8px;font-size:18px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.po span{color:var(--fg2);font-size:15px}.po .pb{height:4px;margin-top:-10px;margin-left:10px;margin-right:10px;position:relative;border-radius:2px;background:rgba(255,255,255,.35)}.po .pb i{display:block;height:100%;background:#fff;border-radius:2px}
.ag{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:16px 14px}.ap{text-align:center;color:var(--fg2);font-size:14px}.ap img{width:100%;aspect-ratio:1;border-radius:23%;object-fit:cover;display:block;box-shadow:0 4px 14px rgba(0,0,0,.28);background:var(--glass)}.ap div{margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.tabs{position:fixed;left:50%;bottom:max(16px,env(safe-area-inset-bottom));transform:translateX(-50%);display:flex;gap:2px;padding:4px;border-radius:999px;z-index:5;box-shadow:0 8px 30px rgba(0,0,0,.3)}
.tabs.g{background:rgba(34,34,40,.78)}body.light .tabs.g{background:rgba(255,255,255,.86)}
.tabs button{margin:0;display:flex;gap:8px;align-items:center;background:transparent;color:var(--fg);font-size:17px;font-weight:600;padding:12px 18px;border-radius:999px}.tabs button.on{background:var(--glass2)}.tabs svg{width:18px;height:18px}
.sheet{position:fixed;inset:0;z-index:9;background:rgba(0,0,0,.45);display:flex;align-items:flex-end}.sheet>div{width:100%;max-width:460px;margin:0 auto;border-radius:28px 28px 0 0;padding:20px 16px max(20px,env(safe-area-inset-bottom));background:var(--glass2);color:var(--fg);-webkit-backdrop-filter:blur(30px);backdrop-filter:blur(30px)}
body.light .sheet>div{background:rgba(255,255,255,.92)}.sheet h4{margin:0 0 12px;font-size:18px}.sheet .row button{background:var(--glass);color:var(--fg);border:1px solid var(--rim)}
#msg{position:fixed;top:max(10px,env(safe-area-inset-top));left:50%;transform:translateX(-50%);z-index:20;padding:10px 16px;border-radius:999px;background:rgba(20,20,24,.85);-webkit-backdrop-filter:blur(20px);backdrop-filter:blur(20px);max-width:86vw;text-align:center;font-size:15px}#msg:empty{display:none}
#manage{padding-bottom:120px}

/* Fields, buttons and cards: the remote's frosted glass everywhere on the page (Manage and the sheets too). */
body{font-family:-apple-system,BlinkMacSystemFont,"SF Pro Text",Inter,Roboto,"Segoe UI",sans-serif}
#manage{max-width:460px;padding:max(14px,env(safe-area-inset-top)) 16px 120px}
#manage h1{font-size:38px;letter-spacing:-.02em;margin:10px 2px 4px}#manage .lead{color:var(--fg2);margin:0 2px 14px}
#manage h2{font-size:22px;letter-spacing:0;text-transform:none;color:var(--fg);margin:30px 2px 6px}#manage p{color:var(--fg2);margin:2px 2px 12px;font-size:15px}
#manage b{color:var(--fg)}#manage a{color:var(--fg)}
input[type=text],input[type=password],input[type=search],input[type=url],input:not([type]),textarea,select{display:block;width:100%;box-sizing:border-box;margin:10px 0 0;
padding:15px 18px;border-radius:18px;border:1px solid var(--rim);background:var(--glass);color:var(--fg);font-size:17px;line-height:1.3;font-family:inherit;font-weight:500;outline:none;
-webkit-appearance:none;appearance:none;-webkit-backdrop-filter:blur(24px) saturate(1.4);backdrop-filter:blur(24px) saturate(1.4);transition:background .15s,border-color .15s,box-shadow .15s}
input::placeholder,textarea::placeholder{color:var(--fg2);opacity:1}
input:focus,textarea:focus,select:focus{background:var(--glass2);border-color:var(--fg2);box-shadow:0 0 0 4px rgba(255,255,255,.08)}
body.light input:focus,body.light textarea:focus,body.light select:focus{box-shadow:0 0 0 4px rgba(0,0,0,.06)}
textarea{font:14px/1.45 ui-monospace,SFMono-Regular,Menlo,monospace;border-radius:18px;resize:vertical}
select{background-image:linear-gradient(45deg,transparent 50%,currentColor 50%),linear-gradient(135deg,currentColor 50%,transparent 50%);background-position:calc(100% - 22px) 50%,calc(100% - 16px) 50%;background-size:6px 6px;background-repeat:no-repeat;padding-right:44px}
select option{color:#111}
input[type=search]::-webkit-search-decoration{-webkit-appearance:none}
input[type=file]{display:block;width:100%;margin:10px 0 0;color:var(--fg2);font-size:14px}
input[type=file]::file-selector-button{margin-right:12px;padding:10px 16px;border-radius:999px;border:1px solid var(--rim);background:var(--glass);color:var(--fg);font-size:14px;font-weight:600;font-family:inherit}
button{border-radius:999px;padding:14px 22px;font-size:16px;line-height:1.2;font-weight:600;font-family:inherit;background:var(--pill);color:var(--pillfg);margin-top:12px;border:0;transition:transform .12s,background .15s}
button:active{transform:scale(.97)}
button.s{background:var(--glass);color:var(--fg);border:1px solid var(--rim);padding:9px 15px;font-size:14px;margin:0;-webkit-backdrop-filter:blur(24px);backdrop-filter:blur(24px)}
button.s:active{background:var(--glass2)}
button.d,button.s.d{background:rgba(255,69,58,.16);color:#ff6961;border:1px solid rgba(255,69,58,.28)}body.light button.d,body.light button.s.d{color:#d70015}
.row{display:flex;gap:8px;flex-wrap:wrap;margin-top:10px}
.card{background:var(--glass);border:1px solid var(--rim);border-radius:20px;padding:14px 16px;margin-bottom:10px;-webkit-backdrop-filter:blur(24px) saturate(1.4);backdrop-filter:blur(24px) saturate(1.4)}
.card b{font-size:17px}.card small{color:var(--fg2);font-size:13px}
.tag{background:var(--glass2);color:var(--fg);border-radius:999px;padding:2px 8px;font-size:11px;font-weight:600}
.sheet h4{font-size:22px;margin:2px 2px 14px}.sheet button:not(.s){width:100%}
#manage>button:not(.s),#manage>div>button:not(.s){width:100%}
.ok{color:#30d158}.bad{color:#ff6961}

/* The sheets (More, Ask for a show): a header with its close button, round buttons with their names, fields that send from inside. */
.sheet>div{padding-top:10px}.sheet>div::before{content:"";display:block;width:38px;height:5px;border-radius:3px;background:var(--fg2);opacity:.45;margin:0 auto 12px}
.sh{display:flex;align-items:center;justify-content:space-between;margin:0 2px 16px}.sh h4{margin:0;font-size:24px}.sh .cb{width:38px;height:38px;flex-basis:38px}.sh .cb svg{width:18px;height:18px}
.mgrid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:18px 8px;margin:0 0 8px}
button.mk{display:flex;flex-direction:column;align-items:center;gap:8px;background:transparent;border:0;margin:0;padding:0;border-radius:0;color:var(--fg2);font-size:13px;font-weight:600}
.mk i{width:62px;height:62px;border-radius:50%;display:grid;place-items:center;background:var(--glass);border:1px solid var(--rim);color:var(--fg);-webkit-backdrop-filter:blur(24px);backdrop-filter:blur(24px);transition:transform .12s,background .15s}
.mk svg{width:24px;height:24px}button.mk:active{transform:none}button.mk:active i{transform:scale(.92);background:var(--glass2)}
.cap{font-size:13px;font-weight:600;color:var(--fg2);margin:18px 6px 0}
.fld{position:relative;margin-top:10px}.fld input{margin:0;padding-right:64px}
.fld button{position:absolute;right:7px;top:50%;margin:0;padding:0;width:44px;height:44px;border-radius:50%;display:grid;place-items:center;transform:translateY(-50%)}
.fld button svg{width:20px;height:20px}.fld button:active{transform:translateY(-50%) scale(.92)}
.sheet button:not(.s){width:auto}.sheet .fld button{width:44px;flex:0 0 44px}

/* Watch › Live TV: a channel's card, its show's picture (or the channel's logo on glass), LIVE and how far it is. */
.lc{flex:0 0 250px;width:250px;min-width:0;scroll-snap-align:start}.lc .pic{position:relative;width:250px;height:141px;border-radius:14px;overflow:hidden;background:linear-gradient(160deg,rgba(255,255,255,.16),rgba(255,255,255,.04));border:1px solid var(--rim);box-shadow:0 6px 18px rgba(0,0,0,.3)}
.lc .pic img.art{width:100%;height:100%;object-fit:cover;display:block}.lc .pic img.logo{position:absolute;inset:22% 22%;width:56%;height:56%;object-fit:contain}
.lc .pic .fade{position:absolute;inset:auto 0 0 0;height:55%;background:linear-gradient(transparent,rgba(0,0,0,.6))}
.lc .live{position:absolute;left:10px;top:10px;background:#e50914;color:#fff;font-size:11px;font-weight:800;letter-spacing:.06em;padding:3px 7px;border-radius:6px}
.lc .pb{position:absolute;left:10px;right:10px;bottom:10px;height:4px;border-radius:2px;background:rgba(255,255,255,.35);overflow:hidden}.lc .pb i{display:block;height:100%;background:#e50914}
.lc .mark{position:absolute;right:10px;bottom:20px;width:34px;height:20px;object-fit:contain}
.lc b{display:block;margin-top:8px;font-size:17px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.lc span{color:var(--fg2);font-size:14px;display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
/* A wide screen (the page in a computer's browser): the rows fade out at the column's sides instead of a hard cut. */
@media (min-width:520px){.hs{-webkit-mask-image:linear-gradient(to right,transparent 0,#000 16px,#000 calc(100% - 28px),transparent);mask-image:linear-gradient(to right,transparent 0,#000 16px,#000 calc(100% - 28px),transparent)}}
</style></head><body>
<div id="msg"></div>
<div id="remote" class="tab rt">
<div class="top"><div class="seg g" id="profs"></div>
<button class="cb" aria-label="More buttons" onclick="sheet(true)"><svg viewBox="0 0 24 24" fill="currentColor"><circle cx="5" cy="12" r="2"/><circle cx="12" cy="12" r="2"/><circle cx="19" cy="12" r="2"/></svg></button><button class="cb" aria-label="Power" onclick="k('power')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M12 3v8"/><path d="M6.3 6.6a8 8 0 1 0 11.4 0"/></svg></button></div>
<div id="nowbox" class="hide"><div class="now"><img id="nimg" alt=""><div class="t"><b id="nt"></b><span id="ns"></span></div></div>
<div class="bar"><i id="nbar" style="width:0"></i></div><div class="bl"><span id="nl"></span><span id="nm"></span><span id="nr"></span></div></div>
<div class="tr"><button class="cb" aria-label="Previous" onclick="k('prev')"><svg viewBox="0 0 24 24" fill="currentColor"><rect x="5" y="5" width="2.6" height="14" rx="1"/><path d="M19 5.6v12.8a.8.8 0 0 1-1.2.7L8.6 12.7a.8.8 0 0 1 0-1.4l9.2-6.4a.8.8 0 0 1 1.2.7z"/></svg></button><button class="cb" aria-label="Back" onclick="k('rew')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M4.5 12a7.5 7.5 0 1 0 2.2-5.3"/><path d="M4 3.5v4h4"/><text x="12" y="15.2" font-size="7.5" font-weight="700" text-anchor="middle" fill="currentColor" stroke="none">10</text></svg></button><button class="cb" aria-label="Forward" onclick="k('ff')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3"/><path d="M20 3.5v4h-4"/><text x="12" y="15.2" font-size="7.5" font-weight="700" text-anchor="middle" fill="currentColor" stroke="none">10</text></svg></button><button class="cb" aria-label="Next" onclick="k('next')"><svg viewBox="0 0 24 24" fill="currentColor"><rect x="16.4" y="5" width="2.6" height="14" rx="1"/><path d="M5 5.6v12.8a.8.8 0 0 0 1.2.7l9.2-6.4a.8.8 0 0 0 0-1.4L6.2 4.9A.8.8 0 0 0 5 5.6z"/></svg></button><button class="cb" aria-label="Subtitles" onclick="k('captions')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="5.5" width="18" height="13" rx="3"/><path d="M10.5 10.3a2.2 2.2 0 1 0 0 3.4M17 10.3a2.2 2.2 0 1 0 0 3.4" stroke-linecap="round"/></svg></button></div>
<div class="padz g" id="pad"><span class="ch" style="left:50%;top:22px;margin-left:-11px"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M6 15l6-6 6 6"/></svg></span><span class="ch" style="left:50%;bottom:22px;margin-left:-11px"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M6 9l6 6 6-6"/></svg></span>
<span class="ch" style="left:22px;top:50%;margin-top:-11px"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M15 6l-6 6 6 6"/></svg></span><span class="ch" style="right:22px;top:50%;margin-top:-11px"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M9 6l6 6-6 6"/></svg></span><span class="c"></span></div>
<div class="bot"><button class="cb" aria-label="Back" onclick="k('back')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7"/></svg></button><button class="cb" aria-label="Home" onclick="k('home')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"><path d="M4 11l8-6.5 8 6.5V20h-5.5v-5h-5v5H4z"/></svg></button><button class="cb" aria-label="Play or pause" onclick="k('playpause')"><svg viewBox="0 0 24 24" fill="currentColor"><rect x="6.5" y="5" width="3.6" height="14" rx="1"/><rect x="13.9" y="5" width="3.6" height="14" rx="1"/></svg></button>
<div class="vol g"><button aria-label="Volume down" onclick="k('voldown');vb(-1)">&minus;</button><span><svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"><path d="M4 9.5h3.5L12 5.5v13l-4.5-4H4z"/></svg><b id="vv">&ndash;</b></span><button aria-label="Volume up" onclick="k('volup');vb(1)">+</button></div></div>
<button class="ask" onclick="askOpen()"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21"/></svg>Ask for a show</button>
</div>
<div id="watch" class="tab rt hide"><h1 class="big">Watch</h1>
<div id="keepbox"><h3>Keep watching <span id="kwho"></span></h3><div class="hs" id="keep"></div></div>
<div id="livewbox" class="hide"><h3>Live TV <span>· Recently watched</span></h3><div class="hs" id="liverow"></div></div>
<h3>Apps</h3><div class="ag" id="appgrid"></div>
<button class="ask" onclick="askOpen()"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21"/></svg>Ask for a show</button></div>
<div id="more" class="sheet hide" onclick="if(event.target==this)sheet(false)"><div><div class="sh"><h4>More</h4><button class="cb" aria-label="Close" onclick="sheet(false)"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M7 7l10 10M17 7L7 17"/></svg></button></div><div class="mgrid"><button class="mk" onclick="k('menu')"><i><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M5 7h14M5 12h14M5 17h14"/></svg></i>Menu</button><button class="mk" onclick="k('info')"><i><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="8.5"/><path d="M12 11v5.5" stroke-linecap="round"/><circle cx="12" cy="7.8" r="1.2" fill="currentColor" stroke="none"/></svg></i>Info</button><button class="mk" onclick="k('guide')"><i><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="3.5" y="5" width="17" height="14" rx="3"/><path d="M3.5 10h17M9 10v9"/></svg></i>Guide</button><button class="mk" onclick="k('mute')"><i><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"><path d="M3.5 9.5H7l4.5-4v13l-4.5-4H3.5z"/><path d="M15.5 9.5l5 5M20.5 9.5l-5 5"/></svg></i>Mute</button><button class="mk" onclick="k('chup')"><i><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 14l6-6 6 6"/></svg></i>Channel up</button><button class="mk" onclick="k('chdown')"><i><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 10l6 6 6-6"/></svg></i>Channel down</button></div><div class="cap">Type on the TV</div><div class="fld"><input type="text" id="tx" placeholder="Words for the box that’s open there" onkeydown="if(event.key==&quot;Enter&quot;)send('/api/text',{text:document.getElementById('tx').value},'tx')"><button aria-label="Type on the TV" onclick="send('/api/text',{text:document.getElementById('tx').value},'tx')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 19V5M6 11l6-6 6 6"/></svg></button></div><div class="cap">Search Live TV</div><div class="fld"><input type="text" id="sq" placeholder="A channel or a show" onkeydown="if(event.key==&quot;Enter&quot;)send('/api/search',{q:v('sq')},'sq')"><button aria-label="Search Live TV" onclick="send('/api/search',{q:v('sq')},'sq')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><circle cx="11" cy="11" r="6"/><path d="M15.5 15.5L20 20"/></svg></button></div></div></div>
<div id="asks" class="sheet hide" onclick="if(event.target==this)askClose()"><div><div class="sh"><h4>Ask for a show</h4><button class="cb" aria-label="Close" onclick="askClose()"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M7 7l10 10M17 7L7 17"/></svg></button></div><div class="cap">The keyboard’s mic works too</div><div class="fld"><input type="text" id="askq" placeholder="A title, an actor or a genre" enterkeyhint="search" onkeydown="if(event.key==&quot;Enter&quot;)askGo()"><button aria-label="The keyboard’s mic works too" onclick="askGo()"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><circle cx="11" cy="11" r="6"/><path d="M15.5 15.5L20 20"/></svg></button></div></div></div>
<main id="manage" class="tab hide">
<h1>Glassio</h1><p class="lead">Manage your TV from here &middot; &#1573;&#1583;&#1575;&#1585;&#1577; &#1575;&#1604;&#1578;&#1604;&#1601;&#1586;&#1610;&#1608;&#1606; &#1605;&#1606; &#1607;&#1606;&#1575;</p>
<input id="q" type="search" placeholder="Search" oninput="filt()">

<div id="calbox" style="display:none"><h2>Calendar</h2><p>What you set and the matches you follow, the next 7 days, in your phone’s calendar: it updates itself while you’re home. iPhone: Subscribe. Android: open the link with ICSx⁵ (free), which puts it in Google Calendar on the phone. Google Calendar on its own can’t reach the TV: use Add to calendar on a show instead.</p>
<div class="row"><a id="calsub" href="#"><button class="s">Subscribe</button></a><button class="s" onclick="var t=document.getElementById('calurl');t.select();try{document.execCommand('copy');say('Copied',true)}catch(e){}">Copy link</button></div>
<input type="text" id="calurl" readonly style="margin-top:8px"></div>
<h2>Add-ons</h2><div id="addons"></div>
<input type="text" id="au" placeholder="https://.../manifest.json  or  stremio://..."><button onclick="addAddon()">Add add-on</button>
<div style="display:none"><h2>Background</h2><p>What's behind the home screen. Your pictures and videos live in Glassio's backgrounds folder on the TV.</p>
<div class="row" id="bgm"></div><p id="bgnow"></p>
<input type="text" id="bi" placeholder="Picture link: https://.../photo.jpg"><div class="row"><button onclick="bgLink('image','bi')">Use picture link</button><button class="s" onclick="bgSave('bi')">Save to the TV</button></div>
<input type="text" id="bv" placeholder="Video link: https://.../video.mp4" style="margin-top:12px"><div class="row"><button onclick="bgLink('video','bv')">Use video link</button><button class="s" onclick="bgSave('bv')">Save to the TV</button></div>
<div class="row" style="margin-top:12px"><input type="file" id="bf" multiple accept="image/*,video/*" style="display:none" onchange="bgUp()"><button onclick="document.getElementById('bf').click()">Upload pictures or a video from this phone</button></div>
<p id="bgp"></p><div id="bgfiles"></div></div>
<h2>Apps</h2><p>Open one on the TV, move it up or down on Home, or give it an icon: an image link or one from this phone.</p><div id="apps"></div>
<h2>TMDB token (logos, synopsis, ratings)</h2><p>Paste the <b>API Read Access Token</b> (the long one, starting eyJ...), not the short API Key. themoviedb.org &rarr; Settings &rarr; API.</p><p id="tks"></p><input type="text" id="tk" placeholder="TMDB API Read Access Token"><button onclick="send('/api/tmdb',{token:v('tk')},'tk')">Save token</button>
<h2>Simkl</h2><p>Simkl needs an app id of your own: simkl.com &rarr; Settings &rarr; Developer &rarr; create an app, then paste its Client ID here. The sign-in code then shows on the TV.</p><input type="text" id="skid" placeholder="Simkl Client ID"><button onclick="send('/api/simkl/client',{id:v('skid')},'skid')">Save Simkl client ID</button>
<h2>Live TV sign-in</h2><p>Set up Live TV from here instead of typing with the remote. Xtream Codes: the server, your username and password. M3U: the playlist's link (and its guide's, if it has one). The details stay on your TV.</p><select id="lk" onchange="lkShow()"><option value="xtream">Xtream Codes</option><option value="m3u">M3U link</option><option value="mag">MAG portal</option></select><input type="text" id="ls" placeholder="Server (http://example.com:8080)"><input type="text" id="lu" placeholder="Username" autocomplete="off"><input type="password" id="lp" placeholder="Password" autocomplete="off"><button onclick="send('/api/live/signin',{kind:v('lk'),server:v('ls'),user:v('lu'),pass:v('lp')},'lp')">Sign in</button>
<h2>Home Assistant control</h2><p>Paste into Home Assistant's <b>configuration.yaml</b>, restart it, then use these in automations: <b>rest_command.glassio_tune</b> (channel: a number or a name), <b>glassio_notify</b> (title, message, and image if you like: a link or an entity_picture), <b>glassio_pause</b>, <b>glassio_play</b>. Keep it private: the address has the TV's code. Needs Phone remote on (Settings &rsaquo; System).</p>
<textarea id="hay" rows="12" readonly></textarea><button class="s" onclick="var t=document.getElementById('hay');t.select();try{document.execCommand('copy');say('Copied',true)}catch(e){}">Copy</button>
<h2>Home Assistant webhook</h2><input type="text" id="ha" placeholder="http://homeassistant.local:8123/api/webhook/your_id"><button onclick="send('/api/ha',{url:v('ha')},'ha')">Save webhook</button>
<h2>Calendars on Home</h2><p>An iCal link: in Google Calendar on a computer, the calendar's Settings &rarr; <b>Secret address in iCal format</b>. Its next events show in Home's "At a glance" row.</p><div id="cals"></div><input type="text" id="cl" placeholder="https://calendar.google.com/calendar/ical/.../basic.ics"><button onclick="send('/api/cal/add',{url:v('cl')},'cl')">Add calendar</button>
<h2>Home Assistant readings on Home</h2><p>Its address and a <b>long-lived access token</b> (your Home Assistant profile &rarr; Security &rarr; Long-lived access tokens). Then choose the readings on the TV: Settings &rsaquo; Home &rsaquo; Home Assistant readings.</p><p id="hab"></p><input type="text" id="hu" placeholder="http://homeassistant.local:8123"><input type="password" id="ht" placeholder="Long-lived access token" autocomplete="off" style="margin-top:8px"><button onclick="send('/api/hastate',{url:v('hu'),token:v('ht')},'ht')">Save and check</button>
<h2>Report a problem</h2><p>A text file to send with your report: the version, your TV, your settings and the recent log. Tokens, links, addresses and e-mails are taken out.</p><button onclick="rep()">Download the report</button>
<h2>Backup</h2><p>Everything Glassio has on this TV (settings, sign-ins, app icons, Live TV) in one file, locked with a code you choose: at least 6 characters. Keep the code safe: without it the file can't be opened.</p>
<input type="password" id="bc" placeholder="Code for the backup" autocomplete="new-password"><button onclick="bk()">Download a backup</button>
<p style="margin-top:14px">Restore one: Glassio's settings on the TV are replaced, then it restarts.</p>
<input type="file" id="bkf" accept=".json,application/json"><input type="password" id="rc" placeholder="Code of that backup" autocomplete="off" style="margin-top:8px"><button class="d" onclick="rs()">Restore on the TV</button>
<h2>Apply a design</h2><p>A Live TV design’s 8 digits, from another TV’s Share or a community design: Live TV shows it at once.</p>
<input type="text" id="dsg" placeholder="8 digits" inputmode="numeric"><button onclick="send('/api/design',{code:v('dsg')},'dsg')">Apply on the TV</button>
<h2>Backup to WebDAV</h2><p>Nextcloud, Synology, Koofr, pCloud and others: the weekly backup goes to this folder too, locked with your backup code. Use an <b>app password</b> from your service’s security settings. The last 4 are kept.</p><p id="davs"></p>
<input type="text" id="du" placeholder="https://cloud.example.com/remote.php/dav/files/you/Glassio"><input type="text" id="dn" placeholder="Username" style="margin-top:8px" autocomplete="off"><input type="password" id="dp" placeholder="App password" style="margin-top:8px" autocomplete="new-password">
<div class="row"><button onclick="send('/api/dav',{url:v('du'),user:v('dn'),pass:document.getElementById('dp').value},'dp')">Save</button><button class="s" onclick="send('/api/dav/now',{})">Back up now</button></div>
<h2>Screensaver video links</h2><div id="aerial"></div>
<input type="text" id="av" placeholder="https://.../video.mp4"><button onclick="send('/api/aerial/add',{url:v('av')},'av')">Add video</button>
</main><nav class="tabs g"><button id="tb-remote" class="on" onclick="tab('remote')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="7" y="2.5" width="10" height="19" rx="5"/><circle cx="12" cy="8" r="1.6" fill="currentColor"/></svg>Remote</button><button id="tb-watch" onclick="tab('watch')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3.5" y="3.5" width="7" height="7" rx="2"/><rect x="13.5" y="3.5" width="7" height="7" rx="2"/><rect x="3.5" y="13.5" width="7" height="7" rx="2"/><rect x="13.5" y="13.5" width="7" height="7" rx="2"/></svg>Watch</button><button id="tb-manage" onclick="tab('manage')"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="3.2"/><path d="M12 2.8v2.4M12 18.8v2.4M2.8 12h2.4M18.8 12h2.4M5.5 5.5l1.7 1.7M16.8 16.8l1.7 1.7M5.5 18.5l1.7-1.7M16.8 7.2l1.7-1.7" stroke-linecap="round"/></svg>Manage</button></nav><script>
var T=new URLSearchParams(location.search).get('t')||'',D=null,mt=0;
function v(i){return document.getElementById(i).value.trim()}
function say(t,ok){var m=document.getElementById('msg');m.textContent=t;m.className=ok?'ok':'bad'}
function lkShow(){var k=v('lk');document.getElementById('ls').placeholder=k=='xtream'?'Server (http://example.com:8080)':k=='m3u'?'Playlist link':'Portal address';document.getElementById('lu').placeholder=k=='xtream'?'Username':k=='m3u'?'Guide link (optional)':'MAC address (optional)';document.getElementById('lp').style.display=k=='xtream'?'':'none'}
function api(p,b){return fetch(p+'?t='+encodeURIComponent(T),b?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(b)}:{}).then(function(r){return r.json()})}
function send(p,b,clear){say('...',true);api(p,b).then(function(r){say(r.ok?r.message:r.error,r.ok);if(r.ok){if(clear)document.getElementById(clear).value='';load()}}).catch(function(){say('Cannot reach the TV',false)})}
function bk(){var c=v('bc');if(c.length<6){say('The code needs at least 6 characters',false);return}say('Making the backup... (a few seconds)',true);
api('/api/backup/make',{code:c}).then(function(r){if(!r.ok){say(r.error,false);return}var a=document.createElement('a');a.href=URL.createObjectURL(new Blob([r.file],{type:'application/json'}));a.download=r.name;document.body.appendChild(a);a.click();a.remove();document.getElementById('bc').value='';say('Backup downloaded (also saved in the TV’s Downloads)',true)}).catch(function(){say('Cannot reach the TV',false)})}
function rs(){var f=document.getElementById('bkf').files[0],c=v('rc');if(!f){say('Choose the backup file first',false);return}if(!c){say('Type its code',false);return}
if(!confirm('Replace Glassio’s settings on the TV with this backup?'))return;say('Restoring...',true);var fr=new FileReader();
fr.onload=function(){api('/api/backup/restore',{code:c,file:fr.result}).then(function(r){say(r.ok?r.message:r.error,r.ok);if(r.ok)document.getElementById('rc').value=''}).catch(function(){say('Cannot reach the TV',false)})};fr.readAsText(f)}
function rep(){say('...',true);api('/api/report',{}).then(function(r){if(!r.ok){say(r.error,false);return}var a=document.createElement('a');a.href=URL.createObjectURL(new Blob([r.message],{type:'text/plain'}));a.download='glassio-report.txt';document.body.appendChild(a);a.click();a.remove();say('Report downloaded',true)}).catch(function(){say('Cannot reach the TV',false)})}
function hm(t){return new Date(t).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'})}
function dy(t){var d=new Date(t),n=new Date();if(d.toDateString()==n.toDateString())return 'Today';if(d.toDateString()==new Date(n.getTime()+864e5).toDateString())return 'Tomorrow';return d.toLocaleDateString([],{weekday:'short',day:'numeric',month:'short'})}
function chName(x){return (x.num>0?x.num+'  ':'')+x.name+(x.country?'  '+x.country:'')}
function get(p){return fetch(p+(p.indexOf('?')<0?'?':'&')+'t='+encodeURIComponent(T)).then(function(r){return r.json()})}
function btn(t,cls,f){var b=el('button',cls,t);b.onclick=f;return b}
var calOn=false;
function k(key){api('/api/key',{key:key}).then(function(r){if(!r.ok)say(r.error,false)}).catch(function(){say('Cannot reach the TV',false)})}
function addAddon(){var u=v('au');if(u)send('/api/addon/add',{url:u},'au')}
function el(t,c,x){var e=document.createElement(t);if(c)e.className=c;if(x!==undefined)e.textContent=x;return e}
function item(title,sub,tags){var c=el('div','it'),t=el('div','t'),b=el('b','',title);(tags||[]).forEach(function(g){b.appendChild(el('span','tag',g))});t.appendChild(b);if(sub)t.appendChild(el('small','',sub));c.appendChild(t);return c}
function btn(label,cls,fn){var b=el('button',cls||'',label);b.onclick=fn;return b}
function filt(){var q=v('q').toLowerCase();document.querySelectorAll('section').forEach(function(s){s.classList.toggle('hide',q&&(s.dataset.k+' '+s.textContent).toLowerCase().indexOf(q)<0)})}
function up(pkg,f){say('Uploading…',true);fetch('/api/icon/upload?pkg='+encodeURIComponent(pkg)+'&t='+encodeURIComponent(T),{method:'POST',body:f}).then(function(r){return r.json()}).then(function(r){say(r.ok?r.message:r.error,r.ok);load()}).catch(function(){say('Upload failed',false)})}
function bgLink(k,i){var u=v(i);if(u)send('/api/bg/link',{kind:k,url:u},i)}
function bgSave(i){var u=v(i);if(u)send('/api/bg/download',{url:u,use:true},i)}
function bgUp(){var all=[].slice.call(document.getElementById('bf').files),n=all.length,bad=0,last='',p=document.getElementById('bgp');if(!n)return;say('Uploading...',true);
function end(){p.textContent='';if(n>1)say((n-bad)+' of '+n+' files saved on the TV'+(bad?' · '+last:''),!bad);document.getElementById('bf').value='';load()}
function one(k){if(k>=n)return end();var f=all[k],x=new XMLHttpRequest();
x.open('POST','/api/bg/upload?use='+(n>1?0:1)+'&name='+encodeURIComponent(f.name)+'&t='+encodeURIComponent(T));
x.upload.onprogress=function(e){if(e.lengthComputable)p.textContent='Uploading '+(n>1?(k+1)+' of '+n+' · ':'')+Math.round(e.loaded*100/e.total)+'%'};
x.onload=function(){try{var r=JSON.parse(x.responseText);if(!r.ok){bad++;last=r.error}if(n==1)say(r.ok?r.message:r.error,r.ok)}catch(e){bad++;last='Upload failed';if(n==1)say(last,false)}one(k+1)};
x.onerror=function(){bad++;last='Upload failed';if(n==1)say(last,false);one(k+1)};x.send(f)}
one(0)}
var BGM=[['carousel','Title backdrops'],['image','My picture'],['video','My video'],['aerial','Screensaver']],poll=0;
function haYaml(){var b=location.origin+'/api/ha/',q='?t='+encodeURIComponent(T),h='    method: post\n    content_type: "application/json"\n';
return 'rest_command:\n  glassio_tune:\n    url: "'+b+'tune'+q+'"\n'+h+'    payload: \'{"channel": "{{ channel }}"}\'\n'
+'  glassio_notify:\n    url: "'+b+'notify'+q+'"\n'+h+'    payload: \'{"title": "{{ title }}", "message": "{{ message }}", "image": "{{ image | default("") }}"}\'\n'
+'  glassio_pause:\n    url: "'+b+'pause'+q+'"\n'+h+'    payload: "{}"\n'
+'  glassio_play:\n    url: "'+b+'play'+q+'"\n'+h+'    payload: "{}"\n'}
function load(){document.getElementById('hay').value=haYaml();api('/api/state').then(function(d){
var ds=document.getElementById('davs');ds.textContent=d.dav?('Folder on '+d.dav+(d.davUser?' · '+d.davUser:'')+(d.davPass?' · password saved':'')+(d.davLast?' · last backup '+new Date(d.davLast).toLocaleString():'')):'Not set';
if(d.dav&&!v('du'))document.getElementById('du').placeholder='Saved (type the address again to change it)';if(d.davUser&&!v('dn'))document.getElementById('dn').value=d.davUser;
calOn=!!d.calendar;document.getElementById('calbox').style.display=calOn?'':'none';
if(calOn){var cu=location.host+'/api/live/calendar.ics?t='+encodeURIComponent(T);document.getElementById('calurl').value='webcal://'+cu;document.getElementById('calsub').href='webcal://'+cu}
var a=document.getElementById('addons');a.textContent='';d.addons.forEach(function(x){var c=el('div','card');var t=el('b','',x.name);if(x.account)t.appendChild(el('span','tag',(x.from||'Nuvio')+' account'));c.appendChild(t);c.appendChild(el('small','',x.host));if(!x.account){var r=el('div','row');var b=el('button','s d','Remove');b.onclick=function(){send('/api/addon/remove',{url:x.url})};r.appendChild(b);c.appendChild(r)}a.appendChild(c)});
var g=d.bg,m=document.getElementById('bgm');m.textContent='';BGM.forEach(function(o){var b=el('button',g.mode==o[0]?'':'s',o[1]);b.onclick=function(){send('/api/bg/mode',{mode:o[0]})};m.appendChild(b)});
document.getElementById('bgnow').textContent=(g.image?'Picture: '+g.image+'  ':'')+(g.video?'Video: '+g.video:'');
var bp=document.getElementById('bgp');if(g.downloading){bp.textContent='Downloading '+g.downloading+'...';clearTimeout(poll);poll=setTimeout(load,2000)}else if(g.last&&bp.textContent.indexOf('Downloading')==0){bp.textContent=g.last}
var bl=document.getElementById('bgfiles');bl.textContent='';g.files.forEach(function(f){var c=el('div','card');var t=el('b','',f.name);t.appendChild(el('span','tag',f.video?'video':'picture'));if(f.used)t.appendChild(el('span','tag','in use'));c.appendChild(t);c.appendChild(el('small','',f.mb+' MB'));var r=el('div','row');
var bu=el('button','s','Use');bu.onclick=function(){send('/api/bg/use',{name:f.name})};var bd=el('button','s d','Delete');bd.onclick=function(){if(confirm('Delete '+f.name+'?'))send('/api/bg/delete',{name:f.name})};r.appendChild(bu);r.appendChild(bd);c.appendChild(r);bl.appendChild(c)});
var p=document.getElementById('apps');p.textContent='';d.apps.forEach(function(x){var c=el('div','card');var t=el('b','',x.label);if(x.custom)t.appendChild(el('span','tag','custom'));c.appendChild(t);c.appendChild(el('small','',x.pkg));var r=el('div','row');
var bu=el('button','s','Link');bu.onclick=function(){var u=prompt('Image link');if(u)send('/api/icon/url',{pkg:x.pkg,url:u})};
var fi=el('input');fi.type='file';fi.accept='image/*';fi.style.display='none';fi.onchange=function(){if(fi.files[0])up(x.pkg,fi.files[0])};
var bf=el('button','s','Upload');bf.onclick=function(){fi.click()};
var br=el('button','s d','Reset');br.onclick=function(){send('/api/icon/reset',{pkg:x.pkg})};
var bo=el('button','s','Open');bo.onclick=function(){send('/api/app/open',{pkg:x.pkg})};
var bup=el('button','s','▲');bup.onclick=function(){send('/api/app/move',{pkg:x.pkg,dir:-1})};
var bdn=el('button','s','▼');bdn.onclick=function(){send('/api/app/move',{pkg:x.pkg,dir:1})};
r.appendChild(bo);r.appendChild(bup);r.appendChild(bdn);r.appendChild(bu);r.appendChild(bf);r.appendChild(fi);if(x.custom)r.appendChild(br);c.appendChild(r);p.appendChild(c)});
var ks=document.getElementById('tks');ks.textContent=d.tmdb?'\u2713 Set':d.tmdbShared?'\u2713 Built in: paste your own to use it instead':'Not set';ks.className=d.tmdb||d.tmdbShared?'ok':'';
document.getElementById('tk').placeholder=d.tmdb?'Token saved (type a new one to replace, empty to remove)':'TMDB read access token';
var hs=document.getElementById('ha');hs.previousElementSibling.innerHTML='Home Assistant webhook'+(d.ha?' <span class="ok">&#10003; Set</span>':'');
document.getElementById('ha').placeholder=d.ha?'Webhook saved (type a new one to replace)':'http://homeassistant.local:8123/api/webhook/your_id';
var cz=document.getElementById('cals');cz.textContent='';d.cals.forEach(function(h,i){var c=el('div','card');c.appendChild(el('b','',h));var r=el('div','row');var b=el('button','s d','Remove');b.onclick=function(){send('/api/cal/remove',{i:i})};r.appendChild(b);c.appendChild(r);cz.appendChild(c)});
var hb=document.getElementById('hab');hb.textContent=(d.haBase?'Address: '+d.haBase:'No address yet')+(d.haToken?' · token saved':'');document.getElementById('hu').placeholder=d.haBase||'http://homeassistant.local:8123';
var z=document.getElementById('aerial');z.textContent='';d.aerial.forEach(function(u){var c=el('div','card');c.appendChild(el('small','',u.replace(/^(https?:\/\/[^\/]+).*$/,'$1')));var r=el('div','row');var b=el('button','s d','Remove');b.onclick=function(){send('/api/aerial/remove',{url:u})};r.appendChild(b);c.appendChild(r);z.appendChild(c)})
}).catch(function(){say('Cannot reach the TV',false)})}
load();

var TAB='remote',RV=null,WV=null,vol=-1,volMax=15;
function tab(t){TAB=t;['remote','watch','manage'].forEach(function(n){document.getElementById(n).classList.toggle('hide',n!=t);document.getElementById('tb-'+n).classList.toggle('on',n==t)});window.scrollTo(0,0);if(t=='remote')rLoad();if(t=='watch')wLoad()}
function img(p){return p+(p.indexOf('?')<0?'?':'&')+'t='+encodeURIComponent(T)}
function mins(ms){var m=Math.round(ms/60000);return m<60?m+' min':Math.floor(m/60)+' h '+(m%60)+' min'}
function rLoad(){get('/api/remote').then(function(d){RV=d;document.body.classList.toggle('light',d.look=='light');
var P=document.getElementById('profs');P.textContent='';(d.profiles||[]).forEach(function(p){var b=el('button',p.on?'on':'',p.name);b.onclick=function(){if(p.on)return;say('...',true);api('/api/profile',{id:p.id}).then(function(r){say(r.ok?r.message:r.error,r.ok);rLoad()})};P.appendChild(b)});
P.style.visibility=(d.profiles||[]).length>1?'':'hidden';
var n=d.now,box=document.getElementById('nowbox');box.classList.toggle('hide',!n);if(n){var im=document.getElementById('nimg');
im.className=n.kind=='music'?'sq':'';im.src=n.kind=='music'?(n.art?img('/api/now/art')+'&k='+encodeURIComponent(n.title):''):(n.poster||'');
document.getElementById('nt').textContent=n.title;document.getElementById('ns').textContent=n.sub||'';
var f=n.kind=='music'?(n.dur>0?n.pos/n.dur:0):Math.max(0,n.progress||0);document.getElementById('nbar').style.width=Math.round(f*100)+'%';
document.getElementById('nl').textContent=n.kind=='music'?mins(n.pos)+' in':(f>0?Math.round(f*100)+'% watched':'');
document.getElementById('nm').textContent=n.kind=='music'?(n.app||''):'Keep watching';document.getElementById('nr').textContent=n.kind=='music'&&n.dur>0?'about '+mins(n.dur-n.pos)+' left':'';
box.onclick=n.kind=='watch'?function(){api('/api/cw/open',{key:n.key}).then(function(r){say(r.ok?'Opening '+r.message:r.error,r.ok)})}:null}
if(d.volume){vol=d.volume.v;volMax=d.volume.max;document.getElementById('vv').textContent=vol}}).catch(function(){say('Cannot reach the TV',false)})}
function vb(dir){if(vol<0)return;vol=Math.max(0,Math.min(volMax,vol+dir));document.getElementById('vv').textContent=vol;setTimeout(rLoad,700)}
function wLoad(){get('/api/watch').then(function(d){WV=d;document.getElementById('kwho').textContent=d.profile?'· '+d.profile:'';
var K=document.getElementById('keep');K.textContent='';document.getElementById('keepbox').classList.toggle('hide',!d.keep.length);
d.keep.forEach(function(x){var c=el('div','po'),i=el('img');i.src=x.poster&&x.poster[0]=='/'?img(x.poster):x.poster||'';i.alt=x.title;i.loading='lazy';c.appendChild(i);
if(x.progress>0){var pb=el('div','pb'),pi=el('i');pi.style.width=Math.round(x.progress*100)+'%';pb.appendChild(pi);c.appendChild(pb)}
c.appendChild(el('b','',x.title));c.appendChild(el('span','',x.live?'Live TV':(x.sub||'')));c.onclick=function(){say('...',true);api('/api/cw/open',{key:x.key}).then(function(r){say(r.ok?'Opening '+r.message:r.error,r.ok)})};K.appendChild(c)});
liveRow(d.live);var G=document.getElementById('appgrid');G.textContent='';d.apps.forEach(function(a){var c=el('div','ap'),i=el('img');i.src=img('/api/app/icon?shape=square&pkg='+encodeURIComponent(a.pkg));i.alt='';i.loading='lazy';c.appendChild(i);c.appendChild(el('div','',a.label));
c.onclick=function(){say('...',true);api('/api/app/open',{pkg:a.pkg}).then(function(r){say(r.ok?r.message:r.error,r.ok)})};G.appendChild(c)})}).catch(function(){say('Cannot reach the TV',false)})}

function liveRow(list){var box=document.getElementById('livewbox'),R=document.getElementById('liverow');R.textContent='';box.classList.toggle('hide',!list||!list.length);if(!list)return;var now=Date.now();
list.forEach(function(x){var c=el('div','lc'),p=el('div','pic');
if(x.art){var a=el('img','art');a.src=x.art;a.alt='';a.loading='lazy';p.appendChild(a);p.appendChild(el('div','fade'))}else if(x.logo){var l=el('img','logo');l.src=x.logo;l.alt='';l.loading='lazy';p.appendChild(l)}
if(x.art&&x.logo){var m=el('img','mark');m.src=x.logo;m.alt='';p.appendChild(m)}
if(x.live)p.appendChild(el('span','live','LIVE'));
if(x.start>0&&x.end>x.start&&now>=x.start){var pb=el('div','pb'),pi=el('i');pi.style.width=Math.min(100,Math.round((now-x.start)*100/(x.end-x.start)))+'%';pb.appendChild(pi);p.appendChild(pb)}
c.appendChild(p);c.appendChild(el('b','',x.title||x.name));c.appendChild(el('span','',(x.num>0?x.num+' · ':'')+x.name));
c.onclick=function(){say('...',true);api('/api/live/watch',{id:x.id}).then(function(r){say(r.ok?r.message:r.error,r.ok)})};R.appendChild(c)})}
function sheet(on){document.getElementById('more').classList.toggle('hide',!on)}
function askOpen(){document.getElementById('asks').classList.remove('hide');setTimeout(function(){document.getElementById('askq').focus()},60)}
function askClose(){document.getElementById('asks').classList.add('hide')}
function askGo(){var q=v('askq');if(!q)return;askClose();say('...',true);api('/api/ask',{q:q}).then(function(r){say(r.ok?r.message:r.error,r.ok);if(r.ok)document.getElementById('askq').value=''})}
// A tap on the pad: OK in the middle circle, else the arrow toward where it was tapped (as a remote's ring).
function tapKey(x,y,w,h){var dx=x-w/2,dy=y-h/2;if(dx*dx+dy*dy<=72*72)return 'ok';return Math.abs(dx)/w>Math.abs(dy)/h?(dx>0?'right':'left'):(dy>0?'down':'up')}
var msgT=0;var say0=say;say=function(t,ok){say0(t,ok);clearTimeout(msgT);if(t!='...')msgT=setTimeout(function(){document.getElementById('msg').textContent=''},2600)};
(function(){var pad=document.getElementById('pad'),sx=0,sy=0,x0=0,y0=0,moved=false,down=false,dot=null,STEP=46;
function buzz(){if(navigator.vibrate)navigator.vibrate(8)}
pad.addEventListener('pointerdown',function(e){down=true;moved=false;x0=e.clientX;y0=e.clientY;var b0=pad.getBoundingClientRect();sx=e.clientX-b0.left;sy=e.clientY-b0.top;pad.setPointerCapture(e.pointerId);var r=pad.getBoundingClientRect();
dot=el('span','dot');dot.style.left=(e.clientX-r.left)+'px';dot.style.top=(e.clientY-r.top)+'px';pad.appendChild(dot)});
pad.addEventListener('pointermove',function(e){if(!down)return;var dx=e.clientX-x0,dy=e.clientY-y0,r=pad.getBoundingClientRect();if(dot){dot.style.left=(e.clientX-r.left)+'px';dot.style.top=(e.clientY-r.top)+'px'}
if(Math.abs(dx)<STEP&&Math.abs(dy)<STEP)return;moved=true;k(Math.abs(dx)>Math.abs(dy)?(dx>0?'right':'left'):(dy>0?'down':'up'));buzz();x0=e.clientX;y0=e.clientY});
function end(){if(!down)return;down=false;if(!moved){k(tapKey(sx,sy,pad.clientWidth,pad.clientHeight));buzz();pad.classList.add('hit');setTimeout(function(){pad.classList.remove('hit')},120)}
if(dot){var d=dot;d.style.opacity=0;setTimeout(function(){d.remove()},260);dot=null}}
pad.addEventListener('pointerup',end);pad.addEventListener('pointercancel',end)})();
setInterval(function(){if(TAB=='remote'&&!document.hidden)rLoad()},4000);
rLoad();
</script></body></html>"""
    }
}
