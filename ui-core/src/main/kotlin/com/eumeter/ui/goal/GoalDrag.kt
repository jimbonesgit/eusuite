package com.eumeter.ui.goal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.SubPeriodUnit

/*
 * DRAGGING IN THE GOAL BUILDER (docs/GOAL_LOGIC_SPEC.md Part 10).
 *
 * A card (or a condition from the shelf) is carried by its grip and let go
 * somewhere in the tree. WHERE it lands is decided by one pure function,
 * [resolveDrop], from the cards' places on screen and the pointer: between
 * two cards of a group, onto a card (the two then become a group), or
 * outside every card (the top level). The composables only report places
 * and the pointer; nothing about landing is decided in them, so it can be
 * tested without a screen.
 */

/** Where a carried card would land. */
sealed class GoalDrop {
    /** Into the group at [group], to stand at [index] among its children as they are now. */
    data class Into(val group: GoalPath, val index: Int) : GoalDrop()

    /** Onto the card at [path]: the two become a group, "all of" or "any of" as the person then says. */
    data class Onto(val path: GoalPath) : GoalDrop()

    /** Outside every card: the top level. */
    object Root : GoalDrop()
}

/** One card's place on screen, in the builder's own coordinates. */
data class GoalBox(
    val path: GoalPath,
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    /** The card is a group (children can be put between its children). */
    val isGroup: Boolean,
    /** The card stands in a group (so something can be put before or after it). */
    val inGroup: Boolean,
) {
    fun holds(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
    val centreY: Float get() = (top + bottom) / 2f
}

/** The share of a card's height, at its top and at its bottom, that means "before" and "after" rather than "onto". */
const val GOAL_DROP_EDGE = 0.28f

/**
 * Where the pointer at ([x], [y]) would put what is carried. [source] is
 * the path of the card being carried, or null for a new condition from the
 * shelf. Null = nowhere (the pointer is over the carried card itself).
 */
fun resolveDrop(boxes: Collection<GoalBox>, x: Float, y: Float, source: GoalPath?): GoalDrop? {
    // The innermost card under the pointer is the one meant.
    val over = boxes.filter { it.holds(x, y) }.maxByOrNull { it.path.size } ?: return GoalDrop.Root
    if (source != null && !GoalTree.canMoveInto(source, over.path)) return null
    if (over.isGroup) {
        val kids = boxes.filter { it.path.size == over.path.size + 1 && it.path.dropLast(1) == over.path }.sortedBy { it.path.last() }
        return GoalDrop.Into(over.path, kids.count { it.centreY < y })
    }
    if (!over.inGroup) return GoalDrop.Onto(over.path)
    val h = (over.bottom - over.top).coerceAtLeast(1f)
    val at = (y - over.top) / h
    val parent = over.path.dropLast(1)
    return when {
        at < GOAL_DROP_EDGE -> GoalDrop.Into(parent, over.path.last())
        at > 1f - GOAL_DROP_EDGE -> GoalDrop.Into(parent, over.path.last() + 1)
        else -> GoalDrop.Onto(over.path)
    }
}

/** What surrounds a place in the tree: the metric a check there looks at, and the slice it is judged within. */
data class GoalContext(val aboutId: Long? = null, val inSub: SubPeriodUnit? = null)

/** The context INSIDE the node at [path] (what a condition put there inherits). */
fun contextAt(root: GoalExpr?, path: GoalPath): GoalContext {
    var ctx = GoalContext()
    var cur = root ?: return ctx
    fun enter(e: GoalExpr) {
        when (e) {
            is GoalExpr.RawCheck -> ctx = ctx.copy(aboutId = e.metricId)
            is GoalExpr.NumSubPeriodFrequency -> ctx = ctx.copy(inSub = e.subPeriod)
            is GoalExpr.StrSubPeriodFrequency -> ctx = ctx.copy(inSub = e.subPeriod)
            else -> {}
        }
    }
    enter(cur)
    for (i in path) {
        cur = cur.kids().getOrNull(i) ?: return ctx
        enter(cur)
    }
    return ctx
}

/**
 * A new condition of [kind] for the place whose surroundings are [ctx].
 * In a compound tile a bare condition has no entries to look at (the tile
 * holds none of its own), so one taken from the shelf there arrives as a
 * check on a member: the first of the matching type, else the first.
 */
fun newCondition(kind: GoalAtomKind, owner: GoalOwner, ctx: GoalContext, about: GoalMetricInfo? = null): GoalExpr {
    val inSub = ctx.inSub != null
    if (!owner.compound) return GoalAtoms.make(kind, owner, owner.owner, inSub)
    val inside = ctx.aboutId?.let { owner.member(it) }
    if (kind.group == GoalShelfGroup.MEMBERS) return GoalAtoms.make(kind, owner, about ?: inside ?: owner.members.firstOrNull(), inSub)
    if (inside != null) return GoalAtoms.make(kind, owner, inside, inSub)
    val m = about ?: owner.members.firstOrNull { GoalAtoms.homeGroup(it.type) == kind.group } ?: owner.members.firstOrNull()
    return GoalExpr.RawCheck(m?.id ?: 0L, GoalAtoms.make(kind, owner, m, inSub))
}

/** What is being carried: a card of the tree, or a new condition from the shelf. */
sealed class GoalCarried {
    abstract val label: String
    data class Card(val path: GoalPath, override val label: String) : GoalCarried()
    data class New(val kind: GoalAtomKind, val about: GoalMetricInfo?, override val label: String) : GoalCarried()
}

/** The carried card dropped at [drop]. A drop onto a card needs "all of" or "any of" first: that is [any]. */
fun applyDrop(root: GoalExpr?, carried: GoalCarried, drop: GoalDrop, owner: GoalOwner, any: Boolean = false): GoalExpr? = when (carried) {
    is GoalCarried.Card -> when {
        root == null -> null
        drop is GoalDrop.Into -> GoalTree.move(root, carried.path, drop.group, drop.index)
        drop is GoalDrop.Onto -> GoalTree.combine(root, carried.path, drop.path, any)
        else -> GoalTree.moveToRoot(root, carried.path)
    }
    is GoalCarried.New -> when {
        root == null -> newCondition(carried.kind, owner, GoalContext(), carried.about)
        drop is GoalDrop.Into -> GoalTree.insert(root, drop.group, drop.index, newCondition(carried.kind, owner, contextAt(root, drop.group), carried.about))
        drop is GoalDrop.Onto -> GoalTree.combineNew(root, drop.path, newCondition(carried.kind, owner, contextAt(root, drop.path.dropLast(1)), carried.about), any)
        else -> GoalTree.add(root, newCondition(carried.kind, owner, GoalContext(), carried.about))
    }
}

/**
 * The drag in progress, held above the builder so the tree, the shelf and
 * a test can all see it. Places are in the coordinates of [container] (the
 * builder's outer box).
 */
class GoalDragState {
    var container: LayoutCoordinates? = null

    // Each card's layout, asked for its place only when a drop is being decided:
    // a place read then is right however the page has scrolled since.
    private class Placed(val at: LayoutCoordinates, val flags: () -> Pair<Boolean, Boolean>)
    private val placed = HashMap<GoalPath, Placed>()

    fun place(path: GoalPath, at: LayoutCoordinates, flags: () -> Pair<Boolean, Boolean>) { placed[path] = Placed(at, flags) }
    fun forget(path: GoalPath) { placed.remove(path) }

    /** Every grip on screen by what it carries (a card's path, a shelf row's key), so a drag can be started from outside: a test's pointer. */
    val grips = HashMap<Any?, LayoutCoordinates>()

    /** The middle of the grip for [key], in the builder's coordinates. */
    fun gripCentre(key: Any?): Offset? {
        val g = grips[key]?.takeIf { it.isAttached } ?: return null
        return inContainer(g, Offset(g.size.width / 2f, g.size.height / 2f))
    }

    /** Where every card is now, in the builder's coordinates. */
    fun boxes(): List<GoalBox> {
        val c = container?.takeIf { it.isAttached } ?: return emptyList()
        return placed.mapNotNull { (path, p) ->
            if (!p.at.isAttached) return@mapNotNull null
            val r = c.localBoundingBoxOf(p.at, clipBounds = false)
            val (group, inGroup) = p.flags()
            GoalBox(path, r.left, r.top, r.right, r.bottom, group, inGroup)
        }
    }
    var carried by mutableStateOf<GoalCarried?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var drop by mutableStateOf<GoalDrop?>(null)
        private set

    fun start(what: GoalCarried, at: Offset) { carried = what; pointer = at; drop = null }

    fun moveTo(at: Offset, root: GoalExpr?, owner: GoalOwner) {
        val c = carried ?: return
        pointer = at
        val d = resolveDrop(boxes(), at.x, at.y, (c as? GoalCarried.Card)?.path)
        // A landing that would change nothing is not offered as one.
        drop = d?.takeIf { c is GoalCarried.New || d is GoalDrop.Onto || applyDrop(root, c, d, owner) != root }
    }

    /** Lets go: the carried thing and where it would land, both cleared. */
    fun end(): Pair<GoalCarried, GoalDrop>? {
        val c = carried
        val d = drop
        carried = null; drop = null
        return if (c != null && d != null) c to d else null
    }

    fun cancel() { carried = null; drop = null }

    /** A point given in [from]'s own coordinates, in the builder's. */
    fun inContainer(from: LayoutCoordinates?, local: Offset): Offset? {
        val c = container ?: return null
        if (from == null || !from.isAttached || !c.isAttached) return null
        return c.localPositionOf(from, local)
    }
}

@Composable
fun rememberGoalDragState(): GoalDragState = remember { GoalDragState() }
