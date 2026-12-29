package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.AutoLook
import com.glasslauncher.tv.data.Settings
import org.json.JSONArray
import org.json.JSONObject

/** What a preset is made of: each can be left as you have it. */
enum class PresetPart(val title: String, val icon: String) {
    COLOURS("Colours and glass", "M12 3a9 9 0 1 0 0 18c1.5 0 2-1 1.5-2.2-.6-1.5.4-2.8 2-2.8H18a3 3 0 0 0 3-3c0-5.5-4-10-9-10zM7.5 11h.01M11 7.5h.01M15.5 8.5h.01"),
    HOME("Home", "M4 11l8-7 8 7v9h-5v-6H9v6H4z"),
    MOVING("Moving", "M3 8h11M3 12h15M3 16h8M18 7l4 5-4 5"),
    WORDS("Words", "M4 19L10 5l6 14M6.2 14h7.6M18 19v-8M16 11h4"),
}

/** A whole look: what it sets, part by part ([sets]: a setting's key and its value), and how each part is told ([says]). */
class Preset(val id: String, val name: String, val about: String, val says: Map<PresetPart, String>, val sets: Map<PresetPart, Map<String, Any>>, val own: Boolean = false) {
    fun values(parts: Collection<PresetPart> = PresetPart.entries): Map<String, Any> = parts.flatMap { sets[it].orEmpty().entries }.associate { it.key to it.value }
}

/** Whole looks, used at once and undone at once; your own; and one for the day, the evening and the night. */
object Presets {
    private fun k(key: String, get: (Settings) -> Any) = key to get
    /** Every setting a preset can have, by part, and how it is now. */
    val KEYS: Map<PresetPart, Map<String, (Settings) -> Any>> = mapOf(
        PresetPart.COLOURS to mapOf(
            k("theme") { it.theme }, k("dockStyle") { it.dockStyle }, k("tileStyle") { it.tileStyle }, k("menuStyle") { it.menuStyle }, k("autoLook") { it.autoLook }, k("autoLookDark") { it.autoLookDark },
            k("accent") { it.accent }, k("highContrast") { it.highContrast }, k("appTiles") { it.appTiles }, k("backdropTint") { it.backdropTint }, k("pageLook") { it.pageLook },
            k("cardStyle") { it.cardStyle }, k("focusColor") { it.focusColor }, k("focusPlate") { it.focusPlate },
        ),
        PresetPart.HOME to mapOf(
            k("homeFirst") { it.homeFirst }, k("homeOrder") { it.homeOrder }, k("homeHidden") { it.homeHidden }, k("dockApps") { it.dockApps }, k("dockLive") { it.dockLive }, k("topShelf") { it.topShelf },
            k("homePosters") { it.homePosters }, k("posterRank") { it.posterRank }, k("posterService") { it.posterService }, k("forYouCards") { it.forYouCards },
            k("homeForYou") { it.homeForYou }, k("homeAuto") { it.homeAuto }, k("homeLive") { it.homeLive }, k("homeAiring") { it.homeAiring }, k("homeMovies") { it.homeMovies }, k("homeSeries") { it.homeSeries },
            k("homeCollections") { it.homeCollections }, k("homeMine") { it.homeMine }, k("recsMode") { it.recsMode }, k("heroSource") { it.heroSource }, k("heroBecause") { it.heroBecause },
            k("titleRich") { it.titleRich }, k("widgetsRow") { it.widgetsRow }, k("homeTicker") { it.homeTicker }, k("topBar") { it.topBar },
            k("sportTab") { it.sportTab }, k("sportPage") { it.sportPage }, k("menuFollowing") { it.menuFollowing }, k("followSoonest") { it.followSoonest }, k("saverMatch") { it.saverMatch }, k("cwNewFirst") { it.cwNewFirst },
            k("imageQuality") { it.imageQuality }, k("prefetchDepth") { it.prefetchDepth }, k("refraction") { it.refraction }, k("glassRes") { it.glassRes }, k("pageScale") { it.pageScale }, k("memTier") { it.memTier },
            k("saverQuality") { it.saverQuality }, k("cacheMb") { it.cacheMb }, k("perfMode") { it.perfMode },
        ),
        PresetPart.MOVING to mapOf(
            k("motion") { it.motion }, k("posterTilt") { it.posterTilt }, k("reduceMotion") { it.reduceMotion }, k("tabMotion") { it.tabMotion }, k("slideAnim") { it.slideAnim }, k("transitionMs") { it.transitionMs },
            k("slowZoom") { it.slowZoom }, k("heroScroll") { it.heroScroll }, k("heroChange") { it.heroChange }, k("heroGallery") { it.heroGallery }, k("homeExpand") { it.homeExpand }, k("cardOpenMs") { it.cardOpenMs },
            k("trailerMode") { it.trailerMode }, k("titleTrailer") { it.titleTrailer }, k("cardTrailerSec") { it.cardTrailerSec }, k("cardTrailerSound") { it.cardTrailerSound }, k("vodAutoplay") { it.vodAutoplay },
        ),
        PresetPart.WORDS to mapOf(k("textSize") { it.textSize }, k("scrollText") { it.scrollText }, k("titleScale") { it.titleScale }, k("synopsisLines") { it.synopsisLines }),
    )

    private fun colours(theme: String, accent: String, vararg more: Pair<String, Any>): Map<String, Any> {
        val (dock, tile) = when (theme) { "bow" -> "clear" to "bow"; "amoled" -> "clear" to "amoled"; else -> theme to theme }      // as Settings.applyThemeAuto
        return mapOf("theme" to theme, "dockStyle" to dock, "tileStyle" to tile, "menuStyle" to tile, "autoLook" to "off", "accent" to accent, "highContrast" to false, "appTiles" to "frosted", "pageLook" to "apple") +
            (if (theme == AutoLook.LIGHT) emptyMap() else mapOf("autoLookDark" to theme)) + more
    }
    private fun moving(vararg more: Pair<String, Any>): Map<String, Any> = mapOf<String, Any>("motion" to "apple", "posterTilt" to true, "reduceMotion" to false, "tabMotion" to "carry", "slideAnim" to "apple") + more
    private val NO_TRAILERS = arrayOf<Pair<String, Any>>("trailerMode" to "off", "titleTrailer" to false, "cardTrailerSec" to 0)
    private fun words(size: String = "normal", vararg more: Pair<String, Any>): Map<String, Any> = mapOf<String, Any>("textSize" to size) + more
    private fun made(name: String, about: String, says: List<String>, vararg sets: Map<String, Any>) =
        Preset(name, name, about, PresetPart.entries.zip(says).toMap(), PresetPart.entries.zip(sets.toList()).toMap())

    /** The Apple TV look, offered once after the update that brought it. */
    val APPLE = made("Apple TV look", "Frosted glass and big pictures. The selected card lifts and leans.",
        listOf("Frosted glass, red", "Your apps in a dock under the picture", "Cards lift and lean, the tabs carry you across", "Normal size"),
        colours("liquid", "red"),
        mapOf("homeFirst" to "apps", "dockApps" to 7, "topShelf" to true, "homePosters" to "tall", "forYouCards" to "large"),
        moving(), words())
    val ALL = listOf(
        APPLE,
        made("Cinematic", "One picture fills the TV and starts to move. Everything else waits below.",
            listOf("Clear glass, and the page takes the picture's colour", "Only the picture; the rows come up as you go down", "Trailers with sound, posters open up", "Normal size"),
            colours("clear", "orange", "backdropTint" to true),
            mapOf("homeFirst" to "picture", "topShelf" to true, "titleRich" to true, "homePosters" to "tall", "forYouCards" to "large", "topBar" to "hide"),
            moving("trailerMode" to "auto", "titleTrailer" to true, "cardTrailerSec" to 3, "cardTrailerSound" to true, "homeExpand" to true, "heroGallery" to true, "slowZoom" to "both", "heroScroll" to "away"), words()),
        made("Midnight", "True black for a dark room. Nothing bright, nothing sudden.",
            listOf("Black, a soft blue, no colour from the picture", "What you were watching first", "Short fades, no trailers", "Normal size"),
            colours("amoled", "apple", "backdropTint" to false),
            mapOf("homeFirst" to "watch"),
            moving("motion" to "smooth", "posterTilt" to false, "tabMotion" to "dissolve", "slideAnim" to "fade", "slowZoom" to "off", "homeExpand" to false, *NO_TRAILERS), words()),
        made("Daylight", "White plates and dark words that hold up in a sunny room.",
            listOf("Black on white, blue", "Your apps in a dock under the picture", "Cards lift, none lean", "Normal size"),
            colours("bow", "apple", "backdropTint" to false),
            mapOf("homeFirst" to "apps", "dockApps" to 7),
            moving("posterTilt" to false), words()),
        made("Simple", "What you were watching and your apps. No suggestions.",
            listOf("Still glass, red", "Continue watching and your apps, no other rows", "A still picture, no trailers", "Large"),
            colours("water_still", "red"),
            mapOf("homeFirst" to "watch", "homeForYou" to false, "homeAuto" to false, "homeLive" to false, "homeAiring" to false, "homeMovies" to false, "homeSeries" to false, "homeCollections" to false, "homeMine" to false,
                "recsMode" to "off", "heroBecause" to false, "widgetsRow" to false, "homeTicker" to false, "sportTab" to false, "topShelf" to false),
            moving("posterTilt" to false, "heroGallery" to false, "slowZoom" to "off", "homeExpand" to false, *NO_TRAILERS), words("large")),
        made("Series nights", "Straight back into the next episode, one after another.",
            listOf("Frosted glass, warm orange", "Continue watching first, new episodes at its front", "Cards lift and lean, the next episode starts by itself", "Normal size"),
            colours("liquid", "orange"),
            mapOf("homeFirst" to "watch", "cwNewFirst" to true, "homeAiring" to true),
            moving("vodAutoplay" to true), words()),
        made("Sport fan", "Your teams first, everywhere.",
            listOf("Frosted glass, green", "Your channels first, with Sport and Following tabs", "Cards lift, none lean", "Normal size"),
            colours("liquid", "green"),
            mapOf("homeFirst" to "live", "homeLive" to true, "sportTab" to true, "sportPage" to true, "menuFollowing" to true, "followSoonest" to true, "homeTicker" to true, "saverMatch" to true),
            moving("posterTilt" to false), words()),
        made("Live TV first", "What's on your channels now, right under the picture.",
            listOf("Still glass, red", "On now on your channels first, Live TV in the dock", "Short fades, no trailers", "Normal size"),
            colours("water_still", "red"),
            mapOf("homeFirst" to "live", "homeLive" to true, "dockLive" to true),
            moving("posterTilt" to false, "tabMotion" to "dissolve", "slideAnim" to "fade", *NO_TRAILERS), words()),
        made("Poster wall", "Tall posters with their numbers, one row after another.",
            listOf("Still glass, red", "What's trending first, all in tall posters", "Posters lean, and stay closed", "Normal size"),
            colours("water_still", "red"),
            mapOf("homeFirst" to "trending", "recsMode" to "always", "homePosters" to "tall", "posterRank" to true, "forYouCards" to "posters"),
            moving("homeExpand" to false), words()),
        made("Neon", "Pink light on moving glass, in the colours of the picture.",
            listOf("Dynamic glass, pink", "Your apps in a dock under the picture", "An outline goes from card to card", "Normal size"),
            colours("water", "pink", "appTiles" to "glass", "backdropTint" to true),
            mapOf("homeFirst" to "apps", "dockApps" to 8),
            moving("motion" to "prime", "posterTilt" to false, "tabMotion" to "open", "slowZoom" to "both"), words()),
        made("Easy to read", "Larger words, strong contrast and fewer things at once.",
            listOf("Black with high contrast, orange", "Five large apps, wide cards, fewer rows", "Nothing moves by itself", "Larger"),
            colours("amoled", "orange", "highContrast" to true, "backdropTint" to false),
            mapOf("homeFirst" to "apps", "dockApps" to 5, "homePosters" to "wide", "forYouCards" to "large", "homeAuto" to false, "homeCollections" to false, "widgetsRow" to false),
            moving("motion" to "smooth", "posterTilt" to false, "reduceMotion" to true, "tabMotion" to "dissolve", "slideAnim" to "fade", "slowZoom" to "off", "homeExpand" to false, *NO_TRAILERS), words("larger", "synopsisLines" to 3)),
        made("Fast", "The lightest Home there is, for a slower TV.",
            listOf("Black plates, no glass", "Lighter pictures, none as you move along your apps", "Short fades, no trailers", "Normal size"),
            colours("amoled", "red", "backdropTint" to false),
            // (As Settings.applyMode("performance").)
            mapOf("topShelf" to false, "imageQuality" to "high", "prefetchDepth" to 2, "refraction" to 0, "glassRes" to 480, "pageScale" to 0.667f, "memTier" to 0, "saverQuality" to "1080-H264", "cacheMb" to 1024, "perfMode" to "performance"),
            moving("motion" to "smooth", "posterTilt" to false, "tabMotion" to "dissolve", "slideAnim" to "fade", "transitionMs" to 300, "heroGallery" to false, "slowZoom" to "off", "homeExpand" to false, *NO_TRAILERS), words()),
    )

    // ── how it is, and changing it

    /** The value of [key] now, whichever part it's in. */
    fun now(s: Settings, key: String): Any? = KEYS.values.firstNotNullOfOrNull { it[key] }?.invoke(s)
    /** Everything a preset can have, as it is now. */
    fun now(s: Settings): Map<String, Any> = KEYS.values.flatMap { it.entries }.associate { it.key to it.value(s) }

    /** Whether anything of [part] is another way in [then] than [now]. Pure. */
    fun changes(part: PresetPart, now: Map<String, Any>, then: Map<String, Any>): Boolean = KEYS.getValue(part).keys.any { !same(now[it], then[it]) }

    internal fun same(a: Any?, b: Any?): Boolean = if (a is Number && b is Number) Math.abs(a.toDouble() - b.toDouble()) < 0.001 else a == b

    private fun json(values: Map<String, *>) = JSONObject().also { o -> values.forEach { (k, v) -> Settings.typed(v)?.let { o.put(k, it) } } }
    private fun value(o: JSONObject?): Any? = when { o == null -> null; o.has("b") -> o.getBoolean("b"); o.has("i") -> o.getInt("i"); o.has("s") -> o.getString("s"); o.has("f") -> o.getDouble("f").toFloat(); else -> null }
    private fun keys(o: JSONObject): List<String> = o.keys().asSequence().toList()
    private fun list(o: JSONObject, name: String): List<String> = o.optJSONArray(name)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
    private fun parsed(undo: String): JSONObject? = if (undo.isBlank()) null else runCatching { JSONObject(undo) }.getOrNull()

    /**
     * What to put back of a preset's [undo] record: its keys still as it set them. One changed by hand since stays
     * (unless the record is from before it was kept what was set). [stored]: the values stored now. Pure.
     */
    internal fun putBack(undo: JSONObject, stored: Map<String, *>): List<String> {
        val set = undo.optJSONObject("set") ?: return list(undo, "keys")
        return list(undo, "keys").filter { !set.has(it) || same(value(set.optJSONObject(it)), stored[it]) }
    }

    /** A change of settings: [keys] to be as [to] has them (one not in it: its default), and the record to keep. */
    internal class Step(val keys: List<String>, val to: JSONObject, val undo: String)

    /** The settings [parts] are about. */
    private fun keysOf(parts: Collection<PresetPart>): Set<String> = parts.flatMapTo(HashSet()) { KEYS.getValue(it).keys }

    /**
     * How it is ([now], over what's [stored]) with what the preset on set put back, in the settings [taken] only: what the
     * next one goes over. Pure.
     */
    internal fun without(now: Map<String, Any>, stored: Map<String, *>, undo: String, taken: Set<String>): Map<String, Any> {
        val o = parsed(undo) ?: return now
        val m = now.toMutableMap()
        for (k in putBack(o, stored)) if (k in taken) (value(o.optJSONObject("base")?.optJSONObject(k)) ?: value(o.optJSONObject("was")?.optJSONObject(k)))?.let { m[k] = it }
        return m
    }

    /** How it would be with [parts] of [p] on: what the small Homes show. [p] null: with none on. */
    fun then(s: Settings, p: Preset?, parts: Collection<PresetPart> = PresetPart.entries): Map<String, Any> =
        without(now(s), s.dumpAll(), s.presetUndo, keysOf(parts)) + p?.values(parts).orEmpty()

    /**
     * Preset [id]'s [values] on, over what's [stored]. What the one before it changed is put back first, so nothing of it
     * stays; but only in the settings [taken] (its parts chosen): a part left out stays as it is, and is remembered as
     * that one's. The record: what there was without any preset (was; base, as [now] has it, a default told too), what was
     * set, and how it was just before (before, after). Pure.
     */
    internal fun useStep(stored: Map<String, *>, undo: String, id: String, values: Map<String, Any>, now: Map<String, Any>, taken: Set<String>): Step {
        val old = parsed(undo)
        val (back, kept) = old?.let { putBack(it, stored) }.orEmpty().partition { it in taken }
        val had = old?.optJSONObject("was")
        val m = stored.toMutableMap()
        for (k in back) value(had?.optJSONObject(k))?.let { m[k] = it } ?: m.remove(k)
        val was = json(m.filterKeys { it in values })
        val base = json(without(now, stored, undo, taken).filterKeys { it in values })
        val set = json(values)
        for (k in kept) {
            had?.optJSONObject(k)?.let { was.put(k, it) }
            old?.optJSONObject("base")?.optJSONObject(k)?.let { base.put(k, it) }
            Settings.typed(stored[k])?.let { set.put(k, it) }
        }
        m.putAll(values)
        val touched = (back + values.keys).distinct()
        val after = json(m.filterKeys { it in touched })
        val o = JSONObject().put("name", id).put("was", was).put("base", base).put("set", set).put("keys", JSONArray((values.keys + kept).distinct()))
            .put("touched", JSONArray(touched)).put("before", json(stored.filterKeys { it in touched })).put("after", after)
        old?.let { o.put("last", trimmed(it, STEPS)) }
        return Step(touched, after, o.toString())
    }

    /** One step back: how it was before the preset on, that one's own record with it. What was changed by hand since stays. Pure. */
    internal fun undoStep(stored: Map<String, *>, undo: String): Step? {
        val o = parsed(undo) ?: return null
        val before = o.optJSONObject("before") ?: return Step(putBack(o, stored), o.optJSONObject("was") ?: JSONObject(), "")
        val after = o.optJSONObject("after") ?: JSONObject()
        return Step(list(o, "touched").filter { same(value(after.optJSONObject(it)), stored[it]) }, before, o.optJSONObject("last")?.toString().orEmpty())
    }

    /** How many presets back Undo goes. */
    private const val STEPS = 5
    private fun trimmed(o: JSONObject, left: Int): JSONObject {
        val c = JSONObject(o.toString())
        c.optJSONObject("last")?.let { if (left <= 1) c.remove("last") else c.put("last", trimmed(it, left - 1)) }
        return c
    }

    private fun take(s: Settings, step: Step) { s.restore(step.keys, step.to); s.presetUndo = step.undo; s.writeThemeFile() }

    /** [parts] of [p] on, in the place of the preset that was. */
    fun use(s: Settings, p: Preset, parts: Collection<PresetPart> = PresetPart.entries) {
        val values = p.values(parts)
        if (values.isNotEmpty()) take(s, useStep(s.dumpAll(), s.presetUndo, p.id, values, now(s), keysOf(parts)))
    }

    fun undo(s: Settings) { undoStep(s.dumpAll(), s.presetUndo)?.let { take(s, it) } }

    /** The rest of Glassio (Live TV is another program) told how things look and move now: after a preset, and after undoing one. */
    fun tell(c: android.content.Context, s: Settings) {
        val live = com.glasslauncher.tv.live.LiveHome
        live.setMotion(c, s.primeMotion, s.appleMotion)
        live.setReduceMotion(c, s.reduceMotion)
        live.setScrollText(c, s.scrollText)
        ScrollText.on.value = s.scrollText
        if (s.trailerMode == "on") TrailerGuard.playedWell(c)
    }

    /** Whether to offer the Apple TV look: asked once, and not when it's on already. Pure. */
    fun offerApple(asked: Boolean, motion: String, pageLook: String): Boolean = !asked && !(motion == "apple" && pageLook != "classic")

    /** The preset on (its id), to undo; "" none. */
    fun on(s: Settings): String = parsed(s.presetUndo)?.optString("name").orEmpty()
    fun byId(s: Settings, id: String): Preset? = (ALL + own(s)).firstOrNull { it.id == id }

    // ── your own

    private const val OWN = "own:"
    fun own(s: Settings): List<Preset> = parse(s.myPresets)

    /** Your presets as kept: a name, and every look and Home setting. What this version no longer knows is left out. Pure. */
    internal fun parse(kept: String): List<Preset> {
        val a = runCatching { JSONArray(kept) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            val id = o.optString("id").ifBlank { return@mapNotNull null }
            val v = o.optJSONObject("set") ?: return@mapNotNull null
            val sets = KEYS.mapValues { (_, keys) -> keys(v).filter { it in keys }.mapNotNull { k -> value(v.optJSONObject(k))?.let { k to it } }.toMap() }
            Preset(OWN + id, o.optString("name"), "", emptyMap(), sets, own = true)
        }
    }

    private fun kept(list: List<Triple<String, String, JSONObject>>) = JSONArray().also { a -> list.forEach { (id, name, set) -> a.put(JSONObject().put("id", id).put("name", name).put("set", set)) } }.toString()
    private fun raw(p: Preset) = Triple(p.id.removePrefix(OWN), p.name, json(p.values()))

    /** How everything is now, kept as [name]; its id. */
    fun save(s: Settings, name: String): String {
        val id = System.currentTimeMillis().toString(36)
        s.myPresets = kept(own(s).map(::raw) + Triple(id, name.trim(), json(now(s))))
        return OWN + id
    }
    fun rename(s: Settings, id: String, name: String) { s.myPresets = kept(own(s).map { if (it.id == id) raw(it).copy(second = name.trim()) else raw(it) }) }
    fun update(s: Settings, id: String) { s.myPresets = kept(own(s).map { if (it.id == id) raw(it).copy(third = json(now(s))) else raw(it) }) }
    fun delete(s: Settings, id: String) { s.myPresets = kept(own(s).filter { it.id != id }.map(::raw)) }

    /** A name for the next one: "My look", then "My look 2"… Pure. */
    internal fun nextName(first: String, taken: Collection<String>): String = if (first !in taken) first else (2..99).map { "$first $it" }.first { it !in taken }

    // ── by itself, with the time of day

    /** Day, evening, night: when each starts (minutes after midnight) and its preset's id. */
    class Slot(val name: String, val at: Int, val preset: String)
    fun slots(s: Settings) = listOf(Slot("Day", s.presetDayAt, s.presetDay), Slot("Evening", s.presetEveningAt, s.presetEvening), Slot("Night", s.presetNightAt, s.presetNight))

    /** The one [now] is in (minutes after midnight): the last that started; before the first of the day, the day before's last. Pure. */
    internal fun slotAt(slots: List<Slot>, now: Int): Slot = slots.filter { it.at <= now }.maxByOrNull { it.at } ?: slots.maxBy { it.at }

    /**
     * The preset to put on now, or null: only as a part of the day begins (you may have picked another since), and never
     * while something plays. [last]: the part of the day it was last done for. Pure.
     */
    internal fun due(on: Boolean, kids: Boolean, playing: Boolean, last: String, slot: Slot): String? =
        if (!on || kids || playing || last == mark(slot)) null else slot.preset
    internal fun mark(slot: Slot) = slot.name + "|" + slot.at + "|" + slot.preset

    /** Once a minute: the preset for this part of the day, when it has just begun. */
    fun follow(c: android.content.Context, s: Settings, minute: Int) {
        val slot = slotAt(slots(s), minute)
        val playing = !s.presetAuto || c.getSystemService(android.media.AudioManager::class.java)?.isMusicActive == true
        val id = due(s.presetAuto, s.kidsMode, playing || PresetsPage.open.value, s.presetSlot, slot) ?: return
        s.presetSlot = mark(slot)
        val p = byId(s, id) ?: return      // one of yours, deleted since
        if (on(s) != p.id) { use(s, p); tell(c, s) }
    }
}
