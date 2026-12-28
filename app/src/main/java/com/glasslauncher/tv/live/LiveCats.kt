package com.glasslauncher.tv.live

/**
 * The categories' column, in the channel list and beside the guide: its lines (LiveFold), which group is open, the line
 * in focus, and one being moved among the pinned. `step`, `head`: how far a line and a heading over it go down; `title`:
 * the open group's name, at the top.
 */
internal class LiveCats(private val view: LiveView, private val step: Float, private val head: Float, private val title: Float, private val search: Boolean) {
    private val path = ArrayList<LiveFold.Group>()
    private var stamp = -1
    /** The line in focus, in the open group. */
    var at = 0
        private set
    /** Each line's top, then where they end. */
    var tops = FloatArray(1)
        private set
    /** The ids pinned, while one is on its way to another place; null: none is. */
    private var moved: MutableList<String>? = null
    /** The groups' ids, while one that isn't pinned is on its way. */
    private var ordered: MutableList<String>? = null
    /** What opens comes in from its side: 1 deeper, -1 back up. */
    val slide = Spring.enter(1f)
    var way = 1
        private set

    val group: LiveFold.Group get() = path.last()
    val rows: List<LiveFold.Row> get() = path.lastOrNull()?.rows ?: emptyList()
    val row: LiveFold.Row? get() = rows.getOrNull(at)
    val inside: Boolean get() = path.size > 1
    val moving: Boolean get() = moved != null || ordered != null

    /** Whether some stand behind others. */
    val folded: Boolean get() = path.isNotEmpty() && path[0].rows.any { it.group != null }

    /** The lines as they are now, the focus kept; on category `cat` when it's another (below 0: Search, or a group). */
    fun refresh(cat: Int) {
        if (view.lineup == null) return
        if (stamp != view.catsStamp || path.isEmpty()) {
            stamp = view.catsStamp
            moved = null
            ordered = null
            build(view.pins(), cat)
        }
        val r = row
        if (r == null || r.group == null && r.cat != cat && cat != LiveFold.GROUP) locate(cat)
        place()
    }

    private fun build(pins: List<String>, cat: Int) {
        val was = row
        val before = at
        val keys = path.drop(1).map { it.id }
        path.clear()
        path.add(view.foldCategories(search, pins))
        for (key in keys) path.add(rows.firstOrNull { it.group?.id == key }?.group ?: break)
        val open = path.size == keys.size + 1
        at = if (!open || was == null) -1
            else if (was.group != null) rows.indexOfFirst { it.group?.id == was.group.id }
            else rows.indexOfFirst { it.cat == cat && it.pinned == was.pinned }
        if (at < 0) at = if (cat == LiveFold.GROUP) Math.max(0, Math.min(before, rows.size - 1)) else rows.indexOfFirst { it.group == null && it.cat == cat }
    }

    /** Opened where category `cat` is, from the top. */
    fun open(cat: Int) {
        if (view.lineup == null) return
        moved = null
        ordered = null
        stamp = view.catsStamp
        path.clear()
        path.add(view.foldCategories(search, view.pins()))
        locate(cat)
        place()
        slide.snap(1f)
    }

    private fun locate(cat: Int) {
        val root = path[0]
        val found = LiveFold.find(root, cat)
        path.clear()
        path.addAll(found?.first ?: listOf(root))
        at = found?.second ?: 0
    }

    private fun place() {
        val rows = rows
        tops = FloatArray(rows.size + 1)
        var y = if (inside) title else 0f
        for (i in rows.indices) {
            if (rows[i].heading != null) y += head
            tops[i] = y
            y += step
        }
        tops[rows.size] = y
    }

    /** How much over the line in focus should show with it: its heading, the open group's name over the first. */
    fun over(): Float = (if (row?.heading != null) head else 0f) + (if (inside && at == 0) title else 0f)

    /** `by` lines down (up); `round`: from an end to the other. True when it went round. */
    fun move(by: Int, round: Boolean): Boolean {
        val n = rows.size
        if (n == 0) return false
        if (round && (at + by < 0 || at + by >= n)) {
            at = (at + by + n) % n
            return n > 2
        }
        at = Math.max(0, Math.min(n - 1, at + by))
        return false
    }

    /** Into the group in focus; false when it isn't one. */
    fun enter(): Boolean {
        val g = row?.group ?: return false
        path.add(g)
        at = 0
        come(1)
        return true
    }

    /** Out of the open group, onto its line; false at the top. */
    fun up(): Boolean {
        if (!inside) return false
        val key = path.removeAt(path.size - 1).id
        at = Math.max(0, rows.indexOfFirst { it.group?.id == key })
        come(-1)
        return true
    }

    private fun come(dir: Int) {
        way = dir
        place()
        slide.snap(0f)
        slide.target = 1f
    }

    /** The category to stand on once the one in focus goes: the next, else the one before; -1: none. */
    fun neighbour(): Int {
        for (i in listOf(at + 1, at - 1)) {
            val r = rows.getOrNull(i) ?: continue
            if (r.group == null && r.cat >= 0) return r.cat
        }
        return -1
    }

    // MARK: - Moving one

    /** The pinned category or group `id` picked up: ↑ ↓ move it. */
    fun carry(id: String) {
        val pins = view.pins()
        if (!pins.contains(id)) return
        while (inside) up()
        slide.snap(1f)
        val i = rows.indexOfFirst { it.pinned && it.id == id }
        if (i < 0) return
        at = i
        moved = pins.toMutableList()
        place()
    }

    /** The group `id` under Browse picked up: ↑ ↓ move it among the others there. */
    fun carryGroup(id: String) {
        while (inside) up()
        slide.snap(1f)
        val i = rows.indexOfFirst { !it.pinned && it.id == id }
        if (i < 0) return
        at = i
        ordered = path[0].order.toMutableList()
        place()
    }

    fun carryBy(by: Int) {
        val list = moved ?: ordered ?: return
        val mine = row ?: return
        val to = rows.getOrNull(at + by)?.takeIf { it.pinned == mine.pinned && it.id.isNotEmpty() } ?: return
        val a = list.indexOf(mine.id)
        val b = list.indexOf(to.id)
        if (a < 0 || b < 0) return
        java.util.Collections.swap(list, a, b)
        path[0] = view.foldCategories(search, moved ?: view.pins(), ordered)
        on(mine)
    }

    /** On `was`'s line, as it stands now. */
    private fun on(was: LiveFold.Row) {
        at = Math.max(0, rows.indexOfFirst { it.pinned == was.pinned && it.id == was.id })
        place()
    }

    /** Put down: here, or (`keep` false) back where it was. */
    fun drop(keep: Boolean) {
        val was = row
        val pins = moved
        val order = ordered
        moved = null
        ordered = null
        if (was == null || pins == null && order == null) return
        if (keep && pins != null) view.setPins(pins)
        else if (keep && order != null) view.setGroupOrder(order)
        path[0] = view.foldCategories(search, view.pins())
        on(was)
    }

    // MARK: - Words

    /** A line's name; a pinned one's country is on its tag. */
    fun name(row: LiveFold.Row): String {
        if (row.group != null) return view.groupName(row.group.key)
        val cg = view.lineup?.categories?.getOrNull(row.cat) ?: return Ui.tr("Buscar", "Search")
        if (!view.isProviders(cg)) return view.nameOfCategory(cg.name)
        if (inside) return LiveFold.label(cg.name ?: "", group.key)
        if (row.pinned || folded) return view.shortCategory(cg)
        return if (byCountry) view.plainCategory(cg.name) else view.nameOfCategory(cg.name)
    }

    fun tag(row: LiveFold.Row): String {
        if (row.group != null) return if (row.pinned) view.groupTag(row.group) else ""
        val cg = view.lineup?.categories?.getOrNull(row.cat) ?: return ""
        if (inside || !view.isProviders(cg)) return ""
        return if (row.pinned || folded) view.shortTag(cg) else if (byCountry) "" else view.tagOfCategory(cg.name)
    }

    private val byCountry: Boolean get() = rows.any { it.heading != null && it.heading != LiveFold.PINNED && it.heading != LiveFold.BROWSE }

    /** How many are in it: channels, or a group's categories. */
    fun count(row: LiveFold.Row): String {
        if (row.group != null) return row.group.size.toString()
        val cg = view.lineup?.categories?.getOrNull(row.cat) ?: return ""
        return if (cg === view.history) "" else cg.channels.size.toString()
    }

    /** A group's size in words: "10 categories". */
    fun size(g: LiveFold.Group): String = g.size.toString() + if (g.key == LiveFold.COUNTRIES) Ui.tr(" países", " countries") else Ui.tr(" categorias", " categories")

    /** What TalkBack says of the line in focus. */
    fun spoken(): String {
        val r = row ?: return ""
        if (r.group != null) return LiveSpeech.join(name(r), size(r.group))
        val cg = view.lineup?.categories?.getOrNull(r.cat) ?: return name(r)
        val code = if (view.isProviders(cg)) view.countryGroup(cg) else null
        return LiveSpeech.join(if (code.isNullOrEmpty()) name(r) else name(r) + ", " + view.countryHeading(code), cg.channels.size.toString() + Ui.tr(" canais", " channels"))
    }
}
