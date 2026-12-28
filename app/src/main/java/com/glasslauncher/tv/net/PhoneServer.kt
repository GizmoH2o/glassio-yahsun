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
    private val now = PhoneNow(app, remoteApi)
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
        if (method == "GET" && path == "/") { respond(c, 200, "text/html", page); return }
        // What's on the TV, what can be found on it, a title's page (PhoneNow).
        if (method == "GET" && path in READS) {
            val said = runCatching {
                when (path) {
                    "/api/now" -> now.now()
                    "/api/find" -> now.find(query(q, "q"), query(q, "part"))
                    "/api/title" -> now.page(query(q, "key"))
                    "/api/person" -> now.person(query(q, "id").toIntOrNull() ?: 0)
                    else -> now.tv()
                }.put("ok", true).toString()
            }
            respond(c, 200, "application/json", said.getOrElse { err(it.message ?: "It didn’t work") })
            return
        }
        if (method == "GET" && path == "/api/state") { respond(c, 200, "application/json", state().toString()); return }
        // The Remote and Watch tabs.
        if (method == "GET" && path == "/api/watch") { respond(c, 200, "application/json", remoteApi.watch().toString()); return }
        if (method == "GET" && (path == "/api/app/icon" || path == "/api/now/art" || path == "/api/keep/art" || path == "/api/live/logo")) {
            val png = runCatching { if (path == "/api/now/art") remoteApi.art() else if (path == "/api/live/logo") remoteApi.logoOf(query(q, "id").toIntOrNull() ?: 0) else if (path == "/api/keep/art") remoteApi.keepArt(query(q, "key")) else remoteApi.icon(java.net.URLDecoder.decode(query(q, "pkg"), "UTF-8"), square = query(q, "shape") == "square") }.getOrNull()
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
                // What the phone needs an answer from: how the player is after it, whether a reminder is on.
                if (path == "/api/player" || path == "/api/remind") {
                    val said = changes.withLock {
                        if (path == "/api/remind") now.remind(j.optInt("id", -1), j.optLong("start"))
                        else now.player(j.optString("do"), j) { press(listOf(it)) }
                    }
                    respond(c, 200, "application/json", said.put("ok", !said.has("error")).toString())
                    return
                }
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

    /** The remote's buttons, one after the other; Home and Guide are Glassio's own. */
    private fun press(keys: List<String>) {
        val run = ArrayList<String>()
        fun flush() { if (run.isNotEmpty()) shell("input keyevent " + run.joinToString(" ")); run.clear() }
        for (k in keys) if (com.glasslauncher.tv.live.AlertBridge.phone(k)) flush() else when (k) {
            "home" -> { flush(); remoteApi.home() }
            "hold" -> { flush(); shell("input keyevent --longpress KEYCODE_DPAD_CENTER") }
            "guide" -> { flush(); remoteApi.guide() }
            else -> run += "KEYCODE_" + (KEYS[k] ?: error("Unknown button"))
        }
        flush()
    }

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
        // What was found or selected: played, its page opened on the TV, in or out of My List, one of its episodes.
        "/api/title/play" -> now.play(j.optString("key"))
        "/api/title/open" -> now.open(j.optString("key"))
        "/api/title/list" -> now.list(j.optString("key"), j.optBoolean("on"))
        "/api/title/episode" -> now.episode(j.optString("key"), j.optInt("season"), j.optInt("number"), j.optString("name").take(200))
        "/api/sleep" -> now.sleep(j.optInt("minutes"))
        "/api/input" -> now.input(j.optString("id"))
        "/api/tv/page" -> now.settings(j.optString("page"))
        "/api/type" -> now.type(j.optString("was"), j.optString("text"), j.optBoolean("go"), j.optBoolean("clear")) { shell(it) }
        // Home: Glassio's own home, as the remote's Home button opens it (a Home press sent through the TV's debugging
        // connection goes past Glassio, to Google TV's home).
        "/api/key" -> {
            // Several pressed faster than the TV takes them come together, in their order.
            val keys = j.optJSONArray("keys")?.let { a -> (0 until minOf(a.length(), 30)).map { a.optString(it) } } ?: listOf(j.optString("key"))
            press(keys)
            "OK"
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
                    com.glasslauncher.tv.live.AlertBridge.words(app, title, message, j.optInt("seconds", 8), image)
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
        private val READS = setOf("/api/now", "/api/find", "/api/title", "/api/person", "/api/tv")
    }

    /** The phone page (assets/phone): its look and its script put in, so it comes in one go. */
    private val page: String by lazy {
        fun part(name: String) = app.assets.open("phone/$name").bufferedReader().use { it.readText() }
        part("page.html").replace("/*look*/", part("page.css")).replace("/*script*/", part("page.js"))
    }
}
