package com.glasslauncher.tv.ui

import android.content.Context
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.Collections
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.MyCollection
import com.glasslauncher.tv.data.NuvioLaunch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Hold OK (or Menu) on a card: one menu everywhere. What it's about at the top; what OK would do, or the card's page,
 * first; then what else it can do; what takes something away last, in red. Nothing goes until its line is pressed.
 */

/** A menu's order and its lines for leaving a list. Pure. */
internal object CardMenu {
    /** The first line stays first (it's the one selected as the menu opens), what removes goes last; the rest as they came. */
    fun <T> order(lines: List<Pair<String, T>>): List<Pair<String, T>> {
        if (lines.size < 2) return lines
        val (gone, kept) = lines.partition { destructiveChoice(it.first) }
        return kept + gone
    }

    /**
     * Where a rule goes, before which lines ([labels], in [order]): after what plays or opens it, and before what removes.
     * Lines that open or play further down (a show's channel, under its reminder) make no group of their own. Pure.
     */
    fun rules(labels: List<String>): Set<Int> {
        val go = labels.takeWhile { MenuIcons.of(it) in GO }.size
        val gone = labels.indexOfFirst { destructiveChoice(it) }
        return setOf(go, gone).filter { it in 1 until labels.size }.toSet()
    }
    private val GO = setOf("play", "demand", "again", "page", "out")

    /** A list a title can be in, and the words that take it out. */
    enum class From(val words: String) {
        MINE("Remove from My List"),
        NUVIO("Remove from my Nuvio library"),
        STREMIO("Remove from my Stremio library"),
        TRAKT("Remove from the Trakt watchlist"),
        SIMKL("Remove from Simkl's Plan to watch"),
        JELLYFIN("Remove from my Jellyfin favourites"),
    }

    /** With the lists in sync a title leaves these together: one line for them all. */
    private val synced = setOf(From.MINE, From.NUVIO, From.TRAKT, From.SIMKL)

    /** The lines for a title that is in [lists]. [sync]: the lists are kept the same. [together]: one line can take it out of them all ([everywhere]), given first when there are several. */
    fun leave(lists: Set<From>, sync: Boolean, together: Boolean = false): List<From> = From.entries.filter {
        if (sync && it in synced) it == From.MINE && lists.any { l -> l in synced }
        else it in lists || it == From.MINE && together && lists.size > 1
    }

    /**
     * Whether [com.glasslauncher.tv.data.Library.takeOut] takes it out of every list it's in ([lists]): with the lists in
     * sync, or when each is one the + saves to as well ([along]). Else it's taken out of each by its own line.
     */
    fun everywhere(lists: Set<From>, along: Set<From>, sync: Boolean) = sync || (lists - From.MINE - along).isEmpty()
}

/** The menu of a title's card on the page it's on ([HomeScreen] gives it); null where cards have none (Kids mode). */
internal val LocalTitleMenu = androidx.compose.runtime.staticCompositionLocalOf<((HeroItem) -> Unit)?> { null }

/** Shows a dialog over the page it's on. */
internal val LocalAsk = androidx.compose.runtime.staticCompositionLocalOf<(DialogState) -> Unit> { {} }

/** [item] in [list]: by its key, else by its id (a list may call its kind otherwise). */
private fun find(list: List<HeroItem>, item: HeroItem) = list.firstOrNull { it.key == item.key } ?: list.firstOrNull { item.id.isNotBlank() && it.id == item.id }

/** What a title's menu says about your lists: adding it, or taking it out of each one it's in. */
internal fun listLines(app: GlassApp, ctx: Context, item: HeroItem): List<Pair<String, () -> Unit>> {
    val lib = app.library
    val inIt = buildMap {
        find(lib.saved.value, item)?.let { put(CardMenu.From.MINE, it) }
        find(lib.nuvioList.value, item)?.let { put(CardMenu.From.NUVIO, it) }
        find(lib.stremioList.value, item)?.let { put(CardMenu.From.STREMIO, it) }
        find(lib.watchlist.value, item)?.let { put(CardMenu.From.TRAKT, it) }
        find(lib.simklList.value, item)?.let { put(CardMenu.From.SIMKL, it) }
        find(lib.jellyfinList.value, item)?.let { put(CardMenu.From.JELLYFIN, it) }
    }
    if (inIt.isEmpty()) return listOf("Add to My List" to { lib.add(item); toast(ctx, "Added to My List · ${item.name}") })
    val later = ctx.applicationContext
    val st = app.settings
    // The lists the + saves to as well (Settings › My List), for a title they can hold.
    val along = buildSet {
        val own = item.id.startsWith("jf:")
        if (st.libraryToNuvio && !own) add(CardMenu.From.NUVIO)
        if (st.libraryToStremio && !own) add(CardMenu.From.STREMIO)
        if (st.libraryToTrakt && item.id.startsWith("tt")) add(CardMenu.From.TRAKT)
        if (st.libraryToSimkl && item.id.startsWith("tt")) add(CardMenu.From.SIMKL)
    }
    val everywhere = CardMenu.everywhere(inIt.keys, along, st.syncAll)
    return CardMenu.leave(inIt.keys, st.syncAll, everywhere).map { from ->
        // As that list has it; one line for the lists in sync: as any of them does.
        val it = inIt[from] ?: inIt.values.first()
        (if (from == CardMenu.From.MINE && !everywhere) "Remove from this TV" else from.words) to {
            when (from) {
                CardMenu.From.MINE -> {
                    if (everywhere && !st.syncAll) takeOut(app, later, it)
                    else {
                        if (st.syncAll) lib.removeEverywhere(it) else lib.remove(it)
                        toast(ctx, (if (everywhere) "Removed from My List" else "Removed from this TV") + " · ${it.name}")
                    }
                }
                CardMenu.From.NUVIO -> lib.removeFromNuvio(it) { ok -> toast(later, if (ok) "Removed from your Nuvio library · ${it.name}" else notOut("Nuvio")) }
                CardMenu.From.STREMIO -> lib.removeFromStremio(it) { ok -> toast(later, if (ok) "Removed from your Stremio library · ${it.name}" else notOut("Stremio")) }
                CardMenu.From.TRAKT -> lib.removeFromWatchlist(it) { ok -> toast(later, if (ok) "Removed from the Trakt watchlist · ${it.name}" else notOut("Trakt")) }
                CardMenu.From.SIMKL -> if (!lib.removeFromSimkl(it) { ok -> toast(later, if (ok) "Removed from Simkl's Plan to watch · ${it.name}" else notOut("Simkl")) })
                    toast(ctx, "Kept on Simkl: removing it would delete your rating · ${it.name}")
                CardMenu.From.JELLYFIN -> lib.removeFromJellyfin(it) { ok -> toast(later, if (ok) "Removed from your Jellyfin favourites · ${it.name}" else notOut("Jellyfin")) }
            }
        }
    }
}

private fun notOut(from: String) = "Couldn't remove it from $from. Try again"

/** Out of My List and the accounts that have it; says which one couldn't be told (it's still in My List then). */
private fun takeOut(app: GlassApp, ctx: Context, item: HeroItem) = app.library.takeOut(item) { failed ->
    toast(ctx, if (failed.isEmpty()) "Removed from My List · ${item.name}" else notOut(failed.joinToString(", ")))
}

/** The ✓ of a title in My List, pressed: asks first, as a card's menu does (it leaves your Nuvio or Stremio library too). */
internal fun leaveMyList(app: GlassApp, ctx: Context, item: HeroItem) = MenuDialog(item.name, listOf("Remove from My List" to {
    takeOut(app, ctx.applicationContext, item)
}), picture = item.poster.ifBlank { item.background }, wide = item.background, logo = item.logo, sub = sheetSub(item), card = true, shape = if (item.poster.isBlank()) MenuArt.WIDE else MenuArt.POSTER)

/**
 * A title's menu: its page, your apps that can play it, your lists and collections. [from]: the collection whose row it's
 * in. [home]: on Home, with the lines for the row and the page.
 */
internal fun titleMenu(app: GlassApp, ctx: Context, item: HeroItem, scope: CoroutineScope, onDialog: (DialogState) -> Unit, onTitle: (HeroItem) -> Unit,
    from: MyCollection? = null, home: Boolean = false): MenuDialog {
    val st = app.settings
    val lines = ArrayList<Pair<String, () -> Unit>>()
    lines += "Open" to { onTitle(item) }
    for (t in NuvioLaunch.all(ctx, st, item)) lines += "Open in ${NuvioLaunch.shortName(t)}" to { NuvioLaunch.open(ctx, st, app.http, item, t) }
    lines += listLines(app, ctx, item)
    if (st.homeMine) lines += "Add to a collection" to {
        scope.launch { delay(80); onDialog(collectionMenu(app, ctx, scope, item, onDialog)) }
        Unit
    }
    if (from != null) lines += "Remove from ${from.name}" to {
        st.myCollections = Collections.write(Collections.toggle(Collections.parse(st.myCollections), from.slot, item))
        toast(ctx, "Removed from ${from.name} · ${item.name}")
    }
    return MenuDialog(item.name, lines, picture = item.poster.ifBlank { item.background }, sub = sheetSub(item), common = home,
        row = if (home) RowHere.name else "", card = true, shape = if (item.poster.isBlank()) MenuArt.WIDE else MenuArt.POSTER,
        wide = item.background, logo = item.logo, pages = mapOf("Add to a collection" to { collectionMenu(app, ctx, scope, item, onDialog) }))
}
