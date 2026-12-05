package com.eumeter.ui.goal

import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import org.json.JSONObject

/*
 * THE GOAL TREE, AS THE BUILDER EDITS IT (docs/GOAL_LOGIC_SPEC.md Part 10).
 *
 * The builder works on the engine's own [GoalExpr] and nothing else: there
 * is no second "UI tree" to translate to and from, so whatever
 * [GoalExpr.fromJson] reads is what is held, and whatever is held is what
 * [GoalExpr.toJson] writes. A part the builder has no control for (a
 * skipped "nth" slice, say) simply stays in the node it belongs to.
 *
 * A place in the tree is a [GoalPath]: the child index taken at each step
 * from the root. Every operation here is pure: tree in, tree out.
 */

/** A place in a goal tree: the child index at each step down from the root; empty = the root. */
typealias GoalPath = List<Int>

/** A group ("all of" / "any of"): the only node that holds any number of children. */
val GoalExpr.isGroup: Boolean get() = this is GoalExpr.And || this is GoalExpr.Or

/**
 * A node with ONE place inside it that must always be filled: the "on each
 * day" condition of a frequency, the check made on another metric.
 */
val GoalExpr.isHolder: Boolean
    get() = this is GoalExpr.NumSubPeriodFrequency || this is GoalExpr.StrSubPeriodFrequency || this is GoalExpr.RawCheck

/** The nodes directly inside [this], in order. */
fun GoalExpr.kids(): List<GoalExpr> = when (this) {
    is GoalExpr.And -> children
    is GoalExpr.Or -> children
    is GoalExpr.NumSubPeriodFrequency -> listOf(subGoal)
    is GoalExpr.StrSubPeriodFrequency -> listOf(subGoal)
    is GoalExpr.RawCheck -> listOf(check)
    else -> emptyList()
}

/** [this] with [kids] inside it instead; a holder takes the first. */
fun GoalExpr.withKids(kids: List<GoalExpr>): GoalExpr = when (this) {
    is GoalExpr.And -> copy(children = kids)
    is GoalExpr.Or -> copy(children = kids)
    is GoalExpr.NumSubPeriodFrequency -> copy(subGoal = kids.first())
    is GoalExpr.StrSubPeriodFrequency -> copy(subGoal = kids.first())
    is GoalExpr.RawCheck -> copy(check = kids.first())
    else -> this
}

object GoalTree {

    /** The node at [path], or null when the path leads nowhere. */
    fun at(root: GoalExpr?, path: GoalPath): GoalExpr? {
        var cur = root ?: return null
        for (i in path) cur = cur.kids().getOrNull(i) ?: return null
        return cur
    }

    /** [root] with the node at [path] changed by [change]; an unknown path changes nothing. */
    fun update(root: GoalExpr, path: GoalPath, change: (GoalExpr) -> GoalExpr): GoalExpr {
        if (path.isEmpty()) return change(root)
        val kids = root.kids()
        val i = path.first()
        if (i !in kids.indices) return root
        return root.withKids(kids.toMutableList().also { it[i] = update(it[i], path.drop(1), change) })
    }

    fun replace(root: GoalExpr, path: GoalPath, with: GoalExpr): GoalExpr = update(root, path) { with }

    /** How deep the tree goes, as Part 10 counts it: one condition is 1; a group or an "on each day" adds a level. */
    fun depth(expr: GoalExpr?): Int = when (expr) {
        null -> 0
        // A check on another metric names WHERE its condition looks; it is not a level of logic.
        is GoalExpr.RawCheck -> depth(expr.check)
        else -> 1 + (expr.kids().maxOfOrNull { depth(it) } ?: 0)
    }

    /** Every node, with its path, parents before children. */
    fun walk(root: GoalExpr?): List<Pair<GoalPath, GoalExpr>> {
        val out = ArrayList<Pair<GoalPath, GoalExpr>>()
        fun go(e: GoalExpr, p: GoalPath) {
            out += p to e
            e.kids().forEachIndexed { i, k -> go(k, p + i) }
        }
        root?.let { go(it, emptyList()) }
        return out
    }

    /**
     * The condition a holder is given when the one inside it is taken away:
     * the plainest thing that is valid there. A frequency's is judged
     * within each of its days, a check's over the period it had before.
     */
    fun fillerFor(holder: GoalExpr): GoalExpr = when (holder) {
        is GoalExpr.NumSubPeriodFrequency -> GoalExpr.NumCount(count = 1, period = GoalPeriod.SubPeriod)
        is GoalExpr.StrSubPeriodFrequency -> GoalExpr.StrCount(count = 1, period = GoalPeriod.SubPeriod)
        is GoalExpr.RawCheck -> when (val c = holder.check) {
            is GoalExpr.BoolInPeriod, is GoalExpr.BoolCount, is GoalExpr.BoolSubPeriodFrequency -> GoalExpr.BoolInPeriod(period = periodOf(c))
            is GoalExpr.StrCount, is GoalExpr.StrLatestIs, is GoalExpr.StrSubPeriodFrequency -> GoalExpr.StrCount(count = 1, period = periodOf(c))
            else -> GoalExpr.NumCount(count = 1, period = periodOf(c))
        }
        else -> GoalExpr.BoolInPeriod()
    }

    /**
     * [root] without the node at [path]. A group left empty goes with it
     * (the engine never meets an empty group); a holder's place is filled
     * again ([fillerFor]). Taking the root away leaves no goal at all.
     */
    fun remove(root: GoalExpr, path: GoalPath): GoalExpr? {
        if (path.isEmpty()) return null
        val parentPath = path.dropLast(1)
        val parent = at(root, parentPath) ?: return root
        val i = path.last()
        if (i !in parent.kids().indices) return root
        if (parent.isHolder) return replace(root, parentPath, parent.withKids(listOf(fillerFor(parent))))
        val left = parent.kids().filterIndexed { k, _ -> k != i }
        return if (left.isEmpty()) remove(root, parentPath) else replace(root, parentPath, parent.withKids(left))
    }

    /** [expr] put into the group at [group], at [index] (clamped). Anything but a group is left alone. */
    fun insert(root: GoalExpr, group: GoalPath, index: Int, expr: GoalExpr): GoalExpr = update(root, group) { g ->
        if (!g.isGroup) g
        else g.withKids(g.kids().toMutableList().also { it.add(index.coerceIn(0, it.size), expr) })
    }

    /**
     * "+ Add condition": no goal yet, [expr] is the goal; a group takes it
     * as its last child; a single condition is PROMOTED to "all of" itself
     * and the new one (Part 10.2).
     */
    fun add(root: GoalExpr?, expr: GoalExpr): GoalExpr = when {
        root == null -> expr
        root.isGroup -> root.withKids(root.kids() + expr)
        else -> GoalExpr.And(listOf(root, expr))
    }

    /** [expr] added at the node at [path]: into a group, or beside anything else (which becomes a group of the two). */
    fun addAt(root: GoalExpr?, path: GoalPath, expr: GoalExpr): GoalExpr {
        if (root == null) return expr
        return update(root, path) { add(it, expr) }
    }

    /** The node at [path] put in a group of its own, so that siblings can be added to it. */
    fun wrap(root: GoalExpr, path: GoalPath, any: Boolean = false): GoalExpr =
        update(root, path) { if (any) GoalExpr.Or(listOf(it)) else GoalExpr.And(listOf(it)) }

    /** A group's "all of" turned to "any of" and back. */
    fun flip(root: GoalExpr, path: GoalPath): GoalExpr = update(root, path) {
        when (it) {
            is GoalExpr.And -> GoalExpr.Or(it.children)
            is GoalExpr.Or -> GoalExpr.And(it.children)
            else -> it
        }
    }

    /** A second copy of the node at [path], right after it; where there is no group to hold both, one is made. */
    fun duplicate(root: GoalExpr, path: GoalPath): GoalExpr {
        val node = at(root, path) ?: return root
        val parent = if (path.isEmpty()) null else at(root, path.dropLast(1))
        return if (parent != null && parent.isGroup) insert(root, path.dropLast(1), path.last() + 1, node)
        else replace(root, path, GoalExpr.And(listOf(node, node)))
    }

    private fun GoalPath.startsWith(other: GoalPath): Boolean = size >= other.size && subList(0, other.size) == other

    /** Can the node at [from] be put at or inside [target]? Never inside itself. */
    fun canMoveInto(from: GoalPath, target: GoalPath): Boolean = !target.startsWith(from)

    /**
     * The node at [from] moved into the group at [group], to stand at
     * [index] among the children as they are NOW (before the move). A move
     * to where it already stands, into itself, or into something that is
     * not a group, changes nothing.
     */
    fun move(root: GoalExpr, from: GoalPath, group: GoalPath, index: Int): GoalExpr {
        if (from.isEmpty() || !canMoveInto(from, group)) return root
        val node = at(root, from) ?: return root
        val target = at(root, group) ?: return root
        if (!target.isGroup) return root
        val at = index.coerceIn(0, target.kids().size)
        if (from.dropLast(1) == group && (at == from.last() || at == from.last() + 1)) return root
        // Put it in first, then take the old one out: the insertion can only
        // shift the old one along within this same group, never empty a
        // group out from under the new place.
        val inserted = insert(root, group, at, node)
        val old = if (from.size > group.size && from.startsWith(group) && from[group.size] >= at) {
            from.toMutableList().also { it[group.size] = it[group.size] + 1 }
        } else from
        return remove(inserted, old) ?: inserted
    }

    /**
     * The node at [from] dropped ONTO the node at [onto]: the two become a
     * group ("all of", or "any of" with [any]) standing where [onto] stood.
     */
    fun combine(root: GoalExpr, from: GoalPath, onto: GoalPath, any: Boolean): GoalExpr {
        if (from.isEmpty() || from == onto || !canMoveInto(from, onto)) return root
        val node = at(root, from) ?: return root
        val target = at(root, onto) ?: return root
        val pair = listOf(target, node)
        val grouped = replace(root, onto, if (any) GoalExpr.Or(pair) else GoalExpr.And(pair))
        // What was at [onto] is now one step further down, first in the new group.
        val old = if (from.startsWith(onto)) onto + 0 + from.drop(onto.size) else from
        return remove(grouped, old) ?: grouped
    }

    /** A new [expr] dropped onto the node at [onto]: a group of the two. */
    fun combineNew(root: GoalExpr, onto: GoalPath, expr: GoalExpr, any: Boolean): GoalExpr = update(root, onto) {
        if (any) GoalExpr.Or(listOf(it, expr)) else GoalExpr.And(listOf(it, expr))
    }

    /** The node at [from] taken out to the top level: last in the root group, or grouped with a root that is one condition. */
    fun moveToRoot(root: GoalExpr, from: GoalPath): GoalExpr = when {
        from.isEmpty() -> root
        root.isGroup -> move(root, from, emptyList(), root.kids().size)
        else -> combine(root, from, emptyList(), any = false)
    }

    /** One place earlier (-1) or later (+1) among its siblings; at the end of the row nothing moves. */
    fun shift(root: GoalExpr, path: GoalPath, by: Int): GoalExpr {
        if (path.isEmpty()) return root
        val parentPath = path.dropLast(1)
        val parent = at(root, parentPath) ?: return root
        if (!parent.isGroup) return root
        val i = path.last()
        val j = i + by
        if (j !in parent.kids().indices) return root
        return replace(root, parentPath, parent.withKids(parent.kids().toMutableList().also { val n = it.removeAt(i); it.add(j, n) }))
    }

    fun canShift(root: GoalExpr?, path: GoalPath, by: Int): Boolean {
        if (root == null || path.isEmpty()) return false
        val parent = at(root, path.dropLast(1)) ?: return false
        return parent.isGroup && (path.last() + by) in parent.kids().indices
    }

    /** The groups the node at [from] could be moved into: every group but its own parent and those inside itself. */
    fun groupsFor(root: GoalExpr?, from: GoalPath): List<GoalPath> =
        walk(root).filter { (p, e) -> e.isGroup && canMoveInto(from, p) && p != from.dropLast(1) }.map { it.first }

    private fun periodOf(e: GoalExpr): GoalPeriod? = when (e) {
        is GoalExpr.BoolInPeriod -> e.period
        is GoalExpr.BoolCount -> e.period
        is GoalExpr.BoolSubPeriodFrequency -> e.period
        is GoalExpr.NumLatest -> e.period
        is GoalExpr.NumSum -> e.period
        is GoalExpr.NumCount -> e.period
        is GoalExpr.NumAverage -> e.period
        is GoalExpr.NumSubPeriodFrequency -> e.period
        is GoalExpr.StrCount -> e.period
        is GoalExpr.StrLatestIs -> e.period
        is GoalExpr.StrSubPeriodFrequency -> e.period
        else -> null
    }
}

/**
 * A stored goal read for EDITING: the tree, or null when any part of it is
 * something this build cannot read.
 *
 * [GoalExpr.fromJson] is forgiving in a way an editor must not be: inside a
 * group it skips a child it does not know and returns the rest. Evaluating
 * the rest is the engine's choice; SAVING the rest would delete what a
 * newer build wrote. So the nodes are counted on both sides, and a tree
 * that lost one is not handed to the builder at all: its owner shows it as
 * kept and leaves it exactly as it is.
 */
fun readableGoal(json: String?): GoalExpr? {
    if (json.isNullOrBlank()) return null
    val raw = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val expr = GoalExpr.fromJson(raw) ?: return null
    return expr.takeIf { GoalTree.walk(it).size == storedNodes(raw) }
}

private fun storedNodes(j: JSONObject): Int {
    var n = 1
    j.optJSONArray("children")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { n += storedNodes(it) } ?: n++ }
    j.optJSONObject("subGoal")?.let { n += storedNodes(it) }
    j.optJSONObject("check")?.let { n += storedNodes(it) }
    return n
}
