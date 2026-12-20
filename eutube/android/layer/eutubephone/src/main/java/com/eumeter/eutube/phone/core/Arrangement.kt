package com.eumeter.eutube.phone.core

/** How one place on home shows what it holds: as today (rows when there are several shelves, a grid for one), always rows, or always one grid. */
enum class Shape { AUTO, ROWS, GRID }

/**
 * One place on home: one of YouTube's sections, one of the person's sources, or home itself with
 * all of them as tiles on one page (core/Together.kt). [key] is "y:HOME", "s:<source id>" or "all".
 * [size] is the tile it has on that page.
 */
data class Place(val key: String, val section: Section? = null, val source: Source? = null, val hidden: Boolean = false, val shape: Shape = Shape.AUTO, val size: TileSize = Together.suggested(section)) {
    val together: Boolean get() = key == Arrangement.ALL
}

/**
 * Home as the person arranged it (docs/GRID_PRINCIPLE.md): YouTube's sections and the person's
 * sources are equal places that can be put in any order, hidden, shown again, and each shown as
 * rows or as a grid. Untouched, it is the suggested arrangement: home with everything on it as
 * tiles, then YouTube's sections in their order, then the sources in theirs. A source added later
 * joins at the end, a section added later beside its neighbour; one that is gone is dropped.
 * Nothing here ever changes by itself.
 */
class Arrangement(private val store: TextStore) {
    /** The places in the person's order, hidden ones included. */
    fun places(sources: List<Source>): List<Place> {
        val all = LinkedHashMap<String, Place>()
        all[ALL] = Place(ALL)
        for (section in Section.values()) all[key(section)] = Place(key(section), section = section)
        for (source in sources) all[key(source)] = Place(key(source), source = source)
        val out = ArrayList<Place>()
        for (row in Rows.decode(store.read(KEY))) {
            val place = all.remove(row.getOrNull(0) ?: continue) ?: continue
            out += place.copy(hidden = row.getOrNull(1) == "hidden", shape = Shape.values().firstOrNull { it.name == row.getOrNull(2) } ?: Shape.AUTO, size = TileSize.values().firstOrNull { it.name == row.getOrNull(3) } ?: place.size)
        }
        // What the arrangement has not met yet: home itself is first; a section goes right after the one before it in the
        // suggested order when the person has that one; anything else simply follows.
        for (place in all.values) {
            val before = place.section?.let { s -> Section.values().getOrNull(s.ordinal - 1) }?.let { b -> out.indexOfFirst { it.section == b } } ?: -1
            when { place.together -> out.add(0, place); before >= 0 -> out.add(before + 1, place); else -> out += place }
        }
        return out
    }

    /** What home shows: the places not hidden. */
    fun shown(sources: List<Source>): List<Place> = places(sources).filter { !it.hidden }

    /** Nothing was ever arranged (or it was put back). */
    val suggested: Boolean get() = store.read(KEY).isNullOrEmpty()

    fun move(sources: List<Source>, key: String, by: Int) {
        val list = places(sources).toMutableList()
        val at = list.indexOfFirst { it.key == key }
        if (at < 0) return
        val to = (at + by).coerceIn(0, list.lastIndex)
        if (to == at) return
        list.add(to, list.removeAt(at))
        save(list)
    }

    /** To place [index] among all places, hidden ones counted: where a dragged tile was let go. */
    fun moveTo(sources: List<Source>, key: String, index: Int) {
        val at = places(sources).indexOfFirst { it.key == key }
        if (at >= 0) move(sources, key, index - at)
    }

    /** To the very front: "put first". */
    fun first(sources: List<Source>, key: String) = move(sources, key, -places(sources).size)

    fun hide(sources: List<Source>, key: String, hidden: Boolean) = change(sources, key) { it.copy(hidden = hidden) }
    fun shape(sources: List<Source>, key: String, shape: Shape) = change(sources, key) { it.copy(shape = shape) }
    fun size(sources: List<Source>, key: String, size: TileSize) = change(sources, key) { it.copy(size = size) }

    private fun change(sources: List<Source>, key: String, how: (Place) -> Place) {
        val list = places(sources)
        if (list.none { it.key == key }) return
        save(list.map { if (it.key == key) how(it) else it })
    }

    /** The arrangement as it is now, to [restore] it by. */
    fun now(): String = store.read(KEY).orEmpty()
    /** Back to the suggested arrangement. What it was is returned, so an undo can [restore] it. */
    fun reset(): String { val was = now(); store.write(KEY, ""); return was }
    /** Make [change]; what the arrangement was before it, or null when nothing changed and there is nothing to take back. */
    fun step(change: () -> Unit): String? { val was = now(); change(); return was.takeIf { it != now() } }
    fun restore(was: String) = store.write(KEY, was)

    private fun save(list: List<Place>) = store.write(KEY, Rows.encode(list.map { listOf(it.key, if (it.hidden) "hidden" else "shown", it.shape.name, it.size.name) }))

    companion object {
        const val KEY = "home.arrangement"
        /** Home itself: every place as a tile on one page. */
        const val ALL = "all"
        fun key(section: Section) = "y:" + section.name
        fun key(source: Source) = "s:" + source.id

        /** Whether a place's shelves are drawn as one grid. */
        fun asGrid(shape: Shape, shelves: Int, arriving: Boolean): Boolean = when (shape) {
            Shape.GRID -> true
            Shape.ROWS -> false
            Shape.AUTO -> !arriving && shelves == 1
        }
    }
}

/**
 * The phone interface's own settings as one text, to keep or to carry to another phone: the
 * person's sources and their arrangement of home. SmartTube's backup knows only SmartTube's own
 * files, so this is beside it. Linked TVs are NOT in it: what the phone holds of a TV is what
 * lets it control that TV, and that does not belong in a file that is passed around.
 */
object PhoneExport {
    private const val HEAD = "eutube phone settings 1"
    private val KEYS = listOf(Sources.KEY, Arrangement.KEY)

    fun write(store: TextStore): String = HEAD + "\n" + Rows.encode(KEYS.map { listOf(it, store.read(it).orEmpty()) }) + "\n"

    /** False, and nothing is changed, when [text] is not such a file. What is read replaces what was there. */
    fun read(text: String, store: TextStore): Boolean {
        val lines = text.replace("\r\n", "\n").trim().split('\n')
        if (lines.firstOrNull()?.trim() != HEAD) return false
        val rows = Rows.decode(lines.drop(1).joinToString("\n")).filter { it.size == 2 && it[0] in KEYS }
        if (rows.isEmpty()) return false
        // Only sources that are sources are taken: a file edited by hand cannot put anything else in.
        for ((key, value) in rows.map { it[0] to it[1] }) store.write(key, value)
        val clean = Sources(store)
        clean.rewrite()
        return true
    }
}
