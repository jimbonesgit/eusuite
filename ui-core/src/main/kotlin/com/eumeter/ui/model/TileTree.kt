package com.eumeter.ui.model

/*
 * A TILE'S CHANNELS AS THE COMPOSER EDITS THEM (docs/TILE_COLOUR_CHANNELS.md
 * section 5).
 *
 * The composer works on [TileChannels] and nothing else: there is no second
 * tree to translate to and from. A place is a [TilePath]: first the channel
 * ([TileTree.COLOUR] or [TileTree.BAR]), then the child index taken at each
 * step down. `[BAR]` alone is what the bar follows.
 *
 * An ingredient "turned round" ([TileSource.Reversed]) is not a level of its
 * own here: it is a mark on the card it turns, so a path never steps through
 * one. Every operation is pure: channels in, channels out, any depth.
 */

/** A place on a tile's channels: the channel, then the child index at each step down. */
typealias TilePath = List<Int>

/** How several ingredients are put together. */
enum class TileJoin(val head: String, val label: String, val about: String) {
    ALL("All of", "All of them", "The weakest one decides"),
    ANY("Any of", "Any of them", "The strongest one decides"),
    MEAN("Average of", "Their average", "Each counts the same"),
    TIMES("Multiplied", "Multiplied", "One scales the other");

    fun make(parts: List<TileSource>): TileSource = when (this) {
        ALL -> TileSource.AllOf(parts); ANY -> TileSource.AnyOf(parts)
        MEAN -> TileSource.Mean(parts); TIMES -> TileSource.Times(parts)
    }

    companion object {
        /** The joining [s] is, when it is one (not looking through "turned round"). */
        fun of(s: TileSource): TileJoin? = when (s) {
            is TileSource.AllOf -> ALL; is TileSource.AnyOf -> ANY
            is TileSource.Mean -> MEAN; is TileSource.Times -> TIMES
            else -> null
        }
    }
}

/** [this] without any "turned round" about it, and whether it is turned (an odd number of times). */
fun TileSource.unturned(): Pair<TileSource, Boolean> {
    var cur = this
    var turned = false
    while (cur is TileSource.Reversed) { turned = !turned; cur = cur.of }
    return cur to turned
}

/** The ingredients directly inside [this] when it is a group (turned round or not); empty otherwise. */
fun TileSource.parts(): List<TileSource> = when (val s = unturned().first) {
    is TileSource.AllOf -> s.of
    is TileSource.AnyOf -> s.of
    is TileSource.Mean -> s.of
    is TileSource.Times -> s.of
    else -> emptyList()
}

/** A group of ingredients (turned round or not). */
val TileSource.isJoined: Boolean get() = TileJoin.of(unturned().first) != null

/** A channel left exactly at its default is not written (so an untouched tile stays untouched). */
fun TileChannels.tidy(): TileChannels = TileChannels(
    saturation = saturation?.takeIf { it != TileChannel() },
    fill = fill?.takeIf { it.on || it.follow != TileSource.Goal || it.from != FillFrom.LEFT },
)

/** Where a carried ingredient would land. */
sealed class TileDrop {
    /** On the channel itself: it follows this and nothing else. */
    data class Wire(val channel: Int) : TileDrop()

    /** Onto the card at [path]: the two are put together, in the way the person then says. */
    data class Onto(val path: TilePath) : TileDrop()

    /** Into the group at [group], to stand at [index] among its ingredients as they are now. */
    data class Into(val group: TilePath, val index: Int) : TileDrop()

    /** Outside every channel: taken off. */
    object Out : TileDrop()
}

/** What is being carried: a card already on a channel, or a new ingredient from the shelf. */
sealed class TileCarried {
    abstract val label: String
    data class Card(val path: TilePath, override val label: String) : TileCarried()
    /**
     * [toBuild]: an ingredient that does not exist until it is built (a goal
     * of its own). It is carried like any other; where it is let go its
     * builder opens, and what is built lands there. [source] only stands in
     * for it while it is carried.
     */
    data class New(val source: TileSource, override val label: String, val toBuild: Boolean = false) : TileCarried()
}

/** One card's place on screen, in the composer's own coordinates. */
data class TileBox(
    val path: TilePath,
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    /** The card is a group (ingredients can be put between its ingredients). */
    val isGroup: Boolean,
    /** The card stands in a group (so something can be put before or after it). */
    val inGroup: Boolean,
) {
    fun holds(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
    val centreY: Float get() = (top + bottom) / 2f
}

/** A channel's whole area on screen (its heading and whatever it follows). */
data class TileZone(val channel: Int, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun holds(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
}

/** The share of a card's height, at its top and at its bottom, that means "before" and "after" rather than "onto". */
const val TILE_DROP_EDGE = 0.28f

/**
 * Where the pointer at ([x], [y]) would put what is carried. [source] is the
 * path of the card being carried, or null for a new ingredient from the
 * shelf. Null = nowhere (over the carried card itself, or a new ingredient
 * held over nothing).
 */
fun resolveTileDrop(boxes: Collection<TileBox>, zones: Collection<TileZone>, x: Float, y: Float, source: TilePath?): TileDrop? {
    // The innermost card under the pointer is the one meant.
    val over = boxes.filter { it.holds(x, y) }.maxByOrNull { it.path.size }
    if (over == null) {
        val zone = zones.firstOrNull { it.holds(x, y) }
        return if (zone != null) TileDrop.Wire(zone.channel) else if (source != null) TileDrop.Out else null
    }
    if (source != null && over.path.size >= source.size && over.path.subList(0, source.size) == source) return null
    if (over.isGroup) {
        val kids = boxes.filter { it.path.size == over.path.size + 1 && it.path.dropLast(1) == over.path }
        return TileDrop.Into(over.path, kids.count { it.centreY < y })
    }
    if (!over.inGroup) return TileDrop.Onto(over.path)
    val at = (y - over.top) / (over.bottom - over.top).coerceAtLeast(1f)
    val parent = over.path.dropLast(1)
    return when {
        at < TILE_DROP_EDGE -> TileDrop.Into(parent, over.path.last())
        at > 1f - TILE_DROP_EDGE -> TileDrop.Into(parent, over.path.last() + 1)
        else -> TileDrop.Onto(over.path)
    }
}

object TileTree {
    const val COLOUR = 0
    const val BAR = 1

    /** The channel's setting, its default when the person never touched it. */
    fun channel(b: TileChannels, channel: Int): TileChannel =
        if (channel == COLOUR) b.saturation ?: TileChannel() else b.fill ?: TileChannel(on = false)

    /** What the channel follows; null when it is off. */
    fun root(b: TileChannels, channel: Int): TileSource? = channel(b, channel).takeIf { it.on }?.follow

    /** The ingredient at [path] (with its "turned round", if it has one); null when the path leads nowhere. */
    fun at(b: TileChannels, path: TilePath): TileSource? {
        var cur = root(b, path.firstOrNull() ?: return null) ?: return null
        for (i in path.drop(1)) cur = cur.parts().getOrNull(i) ?: return null
        return cur
    }

    /** The channel switched on (following what it last followed) or off. */
    fun switch(b: TileChannels, channel: Int, on: Boolean): TileChannels =
        with(b, channel, channel(b, channel).copy(on = on))

    /** The channel follows [source] and nothing else. */
    fun wire(b: TileChannels, channel: Int, source: TileSource): TileChannels =
        with(b, channel, channel(b, channel).copy(on = true, follow = source))

    /** The ingredient at [path] exchanged for [source]. */
    fun replace(b: TileChannels, path: TilePath, source: TileSource): TileChannels = edit(b) { w ->
        val n = w.find(path) ?: return b
        val fresh = node(source)
        n.join = fresh.join; n.leaf = fresh.leaf; n.turned = fresh.turned
        n.kids.clear(); n.kids.addAll(fresh.kids)
    }

    /** The ingredient at [path] taken off. The last one of a channel switches the channel off. */
    fun remove(b: TileChannels, path: TilePath): TileChannels = edit(b) { w -> w.detach(path) ?: return b }

    /** [source] put into the group at [group], at [index]. */
    fun insert(b: TileChannels, group: TilePath, index: Int, source: TileSource): TileChannels = edit(b) { w ->
        val g = w.find(group)?.takeIf { it.join != null } ?: return b
        g.kids.add(index.coerceIn(0, g.kids.size), node(source))
    }

    /** The ingredient at [onto] and [source] made one group, joined as [join]. */
    fun combine(b: TileChannels, onto: TilePath, source: TileSource, join: TileJoin): TileChannels = edit(b) { w ->
        if (!w.group(onto, node(source), join)) return b
    }

    /** The group at [path] joined another way. */
    fun rejoin(b: TileChannels, path: TilePath, join: TileJoin): TileChannels = edit(b) { w ->
        (w.find(path)?.takeIf { it.join != null } ?: return b).join = join
    }

    /** The ingredient at [path] turned round, or turned back. */
    fun turn(b: TileChannels, path: TilePath): TileChannels = edit(b) { w ->
        val n = w.find(path) ?: return b
        n.turned = !n.turned
    }

    /**
     * What was carried, let go at [drop]. A card keeps everything about it
     * (its numbers, its own ingredients) wherever it goes; a drop onto a
     * card needs the way the two are put together first: that is [join].
     * A drop that cannot be made changes nothing.
     */
    fun drop(b: TileChannels, carried: TileCarried, drop: TileDrop, join: TileJoin = TileJoin.ALL): TileChannels = when (carried) {
        is TileCarried.New -> when (drop) {
            is TileDrop.Wire -> wire(b, drop.channel, carried.source)
            is TileDrop.Onto -> combine(b, drop.path, carried.source, join)
            is TileDrop.Into -> insert(b, drop.group, drop.index, carried.source)
            TileDrop.Out -> b
        }
        is TileCarried.Card -> edit(b) { w ->
            val from = carried.path
            fun inside(target: TilePath) = target.size >= from.size && target.subList(0, from.size) == from
            // Where it is going is found BEFORE it is lifted: lifting shifts the indexes after it.
            when (drop) {
                is TileDrop.Wire -> {
                    if (from == listOf(drop.channel)) return b
                    val x = w.detach(from) ?: return b
                    w.roots[drop.channel] = x
                }
                is TileDrop.Onto -> {
                    if (inside(drop.path)) return b
                    val target = w.find(drop.path) ?: return b
                    val x = w.detach(from) ?: return b
                    if (!w.groupNode(target, x, join)) return b
                }
                is TileDrop.Into -> {
                    if (inside(drop.group)) return b
                    val g = w.find(drop.group)?.takeIf { it.join != null } ?: return b
                    val x = w.find(from) ?: return b
                    val before = g.kids.indexOfFirst { it === x }
                    w.detach(from)
                    val at = if (before in 0 until drop.index) drop.index - 1 else drop.index
                    g.kids.add(at.coerceIn(0, g.kids.size), x)
                }
                TileDrop.Out -> w.detach(from) ?: return b
            }
        }
    }

    // ── The working copy: cards with an identity, so one can be lifted and put down by reference ──

    private class Node(var join: TileJoin?, val kids: MutableList<Node>, var leaf: TileSource?, var turned: Boolean) {
        fun source(): TileSource? {
            val j = join
            val plain: TileSource = if (j == null) leaf ?: return null else {
                val parts = kids.mapNotNull { it.source() }
                when (parts.size) {
                    0 -> return null
                    // A group left with one ingredient is that ingredient.
                    1 -> return if (turned) flip(parts[0]) else parts[0]
                    else -> j.make(parts)
                }
            }
            return if (turned) TileSource.Reversed(plain) else plain
        }
    }

    private fun flip(s: TileSource): TileSource = if (s is TileSource.Reversed) s.of else TileSource.Reversed(s)

    private fun node(s: TileSource): Node {
        val (plain, turned) = s.unturned()
        val j = TileJoin.of(plain)
        return if (j == null) Node(null, mutableListOf(), plain, turned)
        else Node(j, plain.parts().map(::node).toMutableList(), null, turned)
    }

    private class Work(b: TileChannels) {
        val roots = arrayOf(root(b, COLOUR)?.let(::node), root(b, BAR)?.let(::node))

        fun find(path: TilePath): Node? {
            var cur = roots.getOrNull(path.firstOrNull() ?: return null) ?: return null
            for (i in path.drop(1)) cur = cur.kids.getOrNull(i) ?: return null
            return cur
        }

        /** Lifts the card at [path] out of where it stands. */
        fun detach(path: TilePath): Node? {
            val n = find(path) ?: return null
            if (path.size == 1) roots[path[0]] = null
            else (find(path.dropLast(1)) ?: return null).kids.removeAt(path.last())
            return n
        }

        private fun holderOf(n: Node, from: Node): Node? {
            if (from.kids.any { it === n }) return from
            return from.kids.firstNotNullOfOrNull { holderOf(n, it) }
        }

        /** [target] and [with] become one group standing where [target] stood. */
        fun groupNode(target: Node, with: Node, join: TileJoin): Boolean {
            val both = Node(join, mutableListOf(target, with), null, false)
            val ch = roots.indexOfFirst { it === target }
            if (ch >= 0) { roots[ch] = both; return true }
            val holder = roots.filterNotNull().firstNotNullOfOrNull { holderOf(target, it) } ?: return false
            holder.kids[holder.kids.indexOfFirst { it === target }] = both
            return true
        }

        fun group(onto: TilePath, with: Node, join: TileJoin): Boolean = find(onto)?.let { groupNode(it, with, join) } ?: false
    }

    private inline fun edit(b: TileChannels, change: (Work) -> Unit): TileChannels {
        val w = Work(b)
        change(w)
        var out = b
        for (ch in intArrayOf(COLOUR, BAR)) {
            val now = w.roots[ch]?.source()
            val was = channel(out, ch)
            // A channel with nothing left to follow is off, and would follow the goal when switched on again.
            out = with(out, ch, when {
                now != null -> was.copy(on = true, follow = now)
                // Already off: what it last followed is kept for when it is switched on again.
                !was.on -> was
                else -> was.copy(on = false, follow = TileSource.Goal)
            })
        }
        return out
    }

    private fun with(b: TileChannels, channel: Int, to: TileChannel): TileChannels =
        (if (channel == COLOUR) b.copy(saturation = to) else b.copy(fill = to)).tidy()
}
