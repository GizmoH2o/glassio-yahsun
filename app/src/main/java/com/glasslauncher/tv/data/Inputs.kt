package com.glasslauncher.tv.data

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The TV's inputs (HDMI) and what is plugged into them, found on their own.
 *
 * - On a TV (Android TV built into the screen, e.g. TCL): the TV's own list of inputs. A device that answers on
 *   HDMI-CEC shows with its own name (PlayStation 5, Apple TV…) in place of "HDMI 2". Opening one switches the
 *   screen to it; Home on the remote comes back to Glassio.
 * - On a box plugged into a TV (Google TV Streamer): the devices on the HDMI-CEC bus, read from the box's CEC
 *   service. Opening one asks the TV to switch to it (CEC "routing change"); Home brings the TV back to the box.
 *   Not every TV follows a switch asked for by another device (some LG TVs don't).
 *
 * Inputs can also sit in the dock as icons (pkg "input:…"), moved, hidden and given their own icon like apps.
 */
object Inputs {
    /** [what]: the device's kind as it says itself over HDMI-CEC ("sound", "box"), when its name came from there; else "". */
    data class Input(val id: String, val label: String, val port: Int, val what: String = "")

    /** Something was plugged in, woke up or went to sleep: the inputs are read again now, not in a few minutes. */
    val changed = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    const val PREFIX = "input:"
    val list = MutableStateFlow<List<Input>>(emptyList())
    /** When Glassio last switched the TV away (the box then brings it back on Home). */
    @Volatile var awayAt = 0L

    fun isInput(pkg: String) = pkg.startsWith(PREFIX)

    /** Blocking. Reads the inputs again (TV list, else CEC devices through the TV's debugging connection). */
    /**
     * The inputs found last time, straight away (kept on the TV): after the TV was off, its CEC list is empty for a
     * while and the PlayStation icon left the dock until it was read again.
     */
    fun load(ctx: Context) {
        if (list.value.isNotEmpty()) return
        val saved = ctx.getSharedPreferences("glass_inputs", Context.MODE_PRIVATE).getString("list", "").orEmpty()
        val l = saved.lines().mapNotNull { ln -> ln.split('\t').takeIf { it.size >= 3 }?.let { Input(it[0], it[1], it[2].toIntOrNull() ?: 0, it.getOrElse(3) { "" }) } }
        if (l.isNotEmpty()) list.value = l
    }

    private fun save(ctx: Context, l: List<Input>) =
        ctx.getSharedPreferences("glass_inputs", Context.MODE_PRIVATE).edit().putString("list", l.joinToString("\n") { "${it.id}\t${it.label}\t${it.port}\t${it.what}" }).apply()

    fun refresh(ctx: Context): List<Input> {
        load(ctx)
        val found = runCatching { tvInputs(ctx).let { if (it.isEmpty()) it else withNames(ctx, it) } }.getOrDefault(emptyList()).ifEmpty { runCatching { cecDevices(ctx) }.getOrDefault(emptyList()) }
        // Nothing answering just now (the TV or the device waking up): the ones known stay.
        val l = found.ifEmpty { list.value }
        if (l != list.value) { list.value = l; save(ctx, l) } else if (found.isNotEmpty()) save(ctx, l)
        // Devices switched through the TV's shell: its quick connection is kept open, so a switch goes out at once.
        if (l.any { it.id.startsWith("cec:") }) LocalShell.warm(ctx)
        return l
    }

    /**
     * The sockets with what's in them: many TVs (TCL) know it over HDMI-CEC but only tell apps "HDMI 3". Asked through the
     * TV's debugging connection, and only once that's known to work: this never puts "Allow USB debugging?" on the screen.
     */
    private fun withNames(ctx: Context, ports: List<Input>): List<Input> {
        if (!(ctx.applicationContext as com.glasslauncher.tv.GlassApp).settings.inputNames) return ports
        val seen = if (LocalShell.worked(ctx)) cecDevices(ctx) else emptyList()
        return named(ports, seen, list.value) { stateOf(ctx, PREFIX + it) }
    }

    /**
     * [ports] named after the devices [seen] on them, a player before the soundbar it goes through. A device asleep isn't
     * always seen: its name ([known]) stays until its socket is empty, or awake with something that doesn't say. Pure.
     */
    internal fun named(ports: List<Input>, seen: List<Input>, known: List<Input>, state: (String) -> Int?): List<Input> = ports.map { p ->
        if (portOf(p.label) == null) return@map p      // named already: by the TV, or by you in its settings
        val here = seen.filter { it.port == p.port && portOf(it.label) == null }
        val dev = here.firstOrNull { it.what != "sound" } ?: here.firstOrNull()
        if (dev != null) return@map p.copy(label = dev.label, what = dev.what)
        val was = known.firstOrNull { it.id == p.id && it.what.isNotEmpty() } ?: return@map p
        val now = state(p.id)
        val gone = now == android.media.tv.TvInputManager.INPUT_STATE_DISCONNECTED || (now == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED && seen.isNotEmpty())
        if (gone) p else p.copy(label = was.label, what = was.what)
    }

    private fun tvInputs(ctx: Context): List<Input> {
        val tm = ctx.getSystemService(Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager ?: return emptyList()
        val all = tm.tvInputList
        val hdmi = all.filter { it.type == android.media.tv.TvInputInfo.TYPE_HDMI }
        val out = mutableListOf<Input>()
        val ports = hdmi.filter { it.parentId == null }
        ports.forEachIndexed { i, p ->
            val name = runCatching { p.loadCustomLabel(ctx)?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: runCatching { p.loadLabel(ctx).toString() }.getOrDefault("HDMI ${i + 1}")
            // (Its own number: the TV lists them in any order.)
            val port = portOf(runCatching { p.loadLabel(ctx).toString() }.getOrDefault("")) ?: portOf(name) ?: (i + 1)
            // The device answering on that port (CEC), by its own name; else the port itself.
            val child = hdmi.firstOrNull { it.parentId == p.id }
            if (child != null) {
                val dev = runCatching { child.loadLabel(ctx).toString() }.getOrDefault(name).ifBlank { name }
                out += Input("tv:${child.id}", dev, port)
            } else out += Input("tv:${p.id}", name, port)
        }
        return out.sortedBy { it.port }
    }

    /** The socket a name gives: 2 for "HDMI 2", "HDMI2 (ARC)". Pure. */
    internal fun portOf(name: String): Int? = Regex("(?i)hdmi\\s*(\\d)").find(name)?.groupValues?.get(1)?.toInt()

    private val devRe = Regex("""logical_address:\s*0x([0-9a-fA-F]+)\s+device_type:\s*(\d+).*?display_name:\s*(.*?)\s+power_status:.*?physical_address:\s*0x([0-9a-fA-F]+)""")

    private fun cecDevices(ctx: Context): List<Input> {
        return cecList(LocalShell.run(ctx, "dumpsys hdmi_control").getOrNull() ?: return emptyList())
    }

    /** The devices in the TV's HDMI-CEC report, but for the TV and this box. Pure. */
    internal fun cecList(out: String): List<Input> {
        // This box's own address (its "mDeviceInfo" line) and the TV (address 0) are left out.
        val own = Regex("""mDeviceInfo:.*?logical_address:\s*0x([0-9a-fA-F]+)""").find(out)?.groupValues?.get(1)?.toIntOrNull(16)
        val section = out.substringAfter("mDeviceInfos:", "").substringBefore("\n  m", "")
        return devRe.findAll(section.ifBlank { out }).mapNotNull { m ->
            val la = m.groupValues[1].toInt(16)
            val pa = m.groupValues[4].toInt(16)
            if (la == 0 || la == own || la == 15) return@mapNotNull null
            val port = (pa shr 12) and 0xF
            val name = m.groupValues[3].trim().ifBlank { "HDMI $port" }
            Input("cec:$la:$pa", name, port, if (m.groupValues[2] == "5") "sound" else "box")
        }.distinctBy { it.id }.sortedBy { it.port }.toList()
    }

    /** What's at an input, by its name, else as the device says ([what]): "game", "box", "disc", "sound", "computer", or "plug" for the socket itself. Pure. */
    fun kind(label: String, what: String = ""): String {
        val l = label.lowercase()
        // (Short ones only as words of their own: "PC", not "UPC".)
        val words = l.split(Regex("[^a-z0-9]+")).toSet()
        fun any(vararg w: String) = w.any { if (it.length <= 3) it in words else it in l }
        return when {
            any("playstation", "ps4", "ps5", "ps3", "xbox", "switch", "nintendo", "wii", "steam deck", "shield", "game") -> "game"
            any("blu-ray", "bluray", "blu ray", "bd player", "dvd", "ubp", "bdp") -> "disc"
            any("sound", "receiver", "avr", "denon", "marantz", "onkyo", "yamaha", "sonos", "arc", "bar") -> "sound"
            any("pc", "laptop", "macbook", "computer", "mac mini", "windows", "desktop") -> "computer"
            any("apple tv", "chromecast", "google tv", "roku", "fire tv", "box", "streamer", "sky", "stb", "mag", "tivo", "decoder", "cable") -> "box"
            else -> what.ifEmpty { "plug" }
        }
    }

    /** What the TV says of a socket: "Ready", "Asleep" (plugged in, off or on standby), "Nothing plugged in"; "" when it doesn't say. Pure. */
    fun stateWords(state: Int?): String = when (state) {
        android.media.tv.TvInputManager.INPUT_STATE_CONNECTED -> "Ready"
        android.media.tv.TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "Asleep"
        android.media.tv.TvInputManager.INPUT_STATE_DISCONNECTED -> "Nothing plugged in"
        else -> ""
    }

    /** The state of the TV's own input [pkg] now; null for one on a box, or when it isn't known. */
    fun stateOf(ctx: Context, pkg: String): Int? {
        val id = pkg.removePrefix(PREFIX).takeIf { it.startsWith("tv:") }?.removePrefix("tv:") ?: return null
        val tm = ctx.getSystemService(Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager ?: return null
        return runCatching { tm.getInputState(id) }.getOrNull()
    }

    /** Switches the screen to [id]. True when it was asked. */
    fun open(ctx: Context, id: String): Boolean {
        val raw = id.removePrefix(PREFIX)
        awayAt = System.currentTimeMillis()
        return if (raw.startsWith("tv:")) runCatching {
            val uri = android.media.tv.TvContract.buildChannelUriForPassthroughInput(raw.removePrefix("tv:"))
            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Glog.w("Input $raw", it) }.isSuccess
        else {
            val la = raw.removePrefix("cec:").substringBefore(':')
            // At once on screen, while the TV switches (the device itself takes a moment to answer).
            list.value.firstOrNull { it.id == raw }?.let { i ->
                android.os.Handler(android.os.Looper.getMainLooper()).post { com.glasslauncher.tv.ui.toast(ctx, "Switching to ${i.label}…") }
            }
            LocalShell.quick(ctx, "cmd hdmi_control deviceselect $la")
            true
        }
    }

    /** Home pressed after Glassio switched the TV away (box only): the TV comes back to this box. */
    fun comeBack(ctx: Context) {
        if (awayAt == 0L) return
        awayAt = 0L
        if (list.value.any { it.id.startsWith("cec:") }) LocalShell.quick(ctx, "cmd hdmi_control otp")
    }

    /** A simple icon for an input: its name with an HDMI mark, see-through like the apps' glyph icons (the icon can be changed like any app's). */
    fun icon(label: String): android.graphics.Bitmap {
        val w = 640; val h = 360
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        // HDMI plug outline.
        p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 10f; p.color = 0xFFFFFFFF.toInt(); p.strokeJoin = android.graphics.Paint.Join.ROUND
        val path = android.graphics.Path().apply {
            moveTo(w * 0.40f, h * 0.20f); lineTo(w * 0.60f, h * 0.20f); lineTo(w * 0.60f, h * 0.30f); lineTo(w * 0.57f, h * 0.38f)
            lineTo(w * 0.43f, h * 0.38f); lineTo(w * 0.40f, h * 0.30f); close()
        }
        c.drawPath(path, p)
        p.style = android.graphics.Paint.Style.FILL; p.textAlign = android.graphics.Paint.Align.CENTER
        p.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        var size = 64f
        p.textSize = size
        while (p.measureText(label) > w * 0.86f && size > 30f) { size -= 4f; p.textSize = size }
        c.drawText(label, w / 2f, h * 0.70f, p)
        return b
    }
}
