package com.eumeter.ui.goal

import com.eumeter.ui.model.ExcludeFilter
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.model.StringValueFilter
import com.eumeter.ui.model.SubPeriodUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The builder's tree operations (docs/GOAL_LOGIC_SPEC.md Part 10.2). Each is
 * what a tap or a drop does; a wrong one silently rewrites somebody's goal,
 * so every one is pinned on a tree small enough to read.
 */
class GoalTreeTest {

    private val a = GoalExpr.NumSum(8000.0, GoalPeriod.Reset)
    private val b = GoalExpr.NumCount(3, GoalPeriod.Reset)
    private val c = GoalExpr.NumAverage(7.0, "over", GoalPeriod.Rolling(168.0))
    private val d = GoalExpr.NumLatest(5.0, "under", null)

    private fun and(vararg e: GoalExpr) = GoalExpr.And(e.toList())
    private fun or(vararg e: GoalExpr) = GoalExpr.Or(e.toList())

    // ── Adding ──────────────────────────────────────────────────────────────

    @Test fun `the first condition is the goal`() = assertEquals(a, GoalTree.add(null, a))

    @Test fun `adding to a single condition promotes it to all of the two`() =
        assertEquals(and(a, b), GoalTree.add(a, b))

    @Test fun `adding to a group appends, and keeps any of as any of`() {
        assertEquals(and(a, b, c), GoalTree.add(and(a, b), c))
        assertEquals(or(a, b, c), GoalTree.add(or(a, b), c))
    }

    @Test fun `adding inside a nested group goes into that group only`() =
        assertEquals(and(a, or(b, c, d)), GoalTree.addAt(and(a, or(b, c)), listOf(1), d))

    // ── Wrap, flip, duplicate, delete ───────────────────────────────────────

    @Test fun `wrap puts one card in a group of its own`() {
        assertEquals(and(a), GoalTree.wrap(a, emptyList()))
        assertEquals(and(a, or(b)), GoalTree.wrap(and(a, b), listOf(1), any = true))
    }

    @Test fun `flip turns all of to any of and back, and leaves a condition alone`() {
        assertEquals(or(a, b), GoalTree.flip(and(a, b), emptyList()))
        assertEquals(and(a, b), GoalTree.flip(or(a, b), emptyList()))
        assertEquals(a, GoalTree.flip(a, emptyList()))
    }

    @Test fun `duplicate puts the copy right after the original`() =
        assertEquals(and(a, b, b, c), GoalTree.duplicate(and(a, b, c), listOf(1)))

    @Test fun `duplicating a lone condition makes a group of the two`() =
        assertEquals(and(a, a), GoalTree.duplicate(a, emptyList()))

    @Test fun `deleting the root leaves no goal`() = assertNull(GoalTree.remove(a, emptyList()))

    @Test fun `deleting a child keeps its group, even with one left`() =
        assertEquals(and(a), GoalTree.remove(and(a, b), listOf(1)))

    @Test fun `deleting a group's last child takes the empty group with it`() {
        assertEquals(and(a), GoalTree.remove(and(a, or(b)), listOf(1, 0)))
        assertNull("an empty root is no goal", GoalTree.remove(and(or(b)), listOf(0, 0)))
    }

    @Test fun `what is inside a frequency cannot be left empty - deleting it puts the plainest condition there`() {
        val freq = GoalExpr.NumSubPeriodFrequency(3, SubPeriodUnit.Day, period = GoalPeriod.Rolling(168.0), subGoal = a)
        val after = GoalTree.remove(freq, listOf(0)) as GoalExpr.NumSubPeriodFrequency
        assertEquals(GoalExpr.NumCount(1, GoalPeriod.SubPeriod), after.subGoal)
        assertEquals(3, after.count)
    }

    // ── Moving (the drag and its menu twins) ────────────────────────────────

    @Test fun `move reorders within a group, by the place it is dropped at`() {
        val tree = and(a, b, c)
        assertEquals(and(b, c, a), GoalTree.move(tree, listOf(0), emptyList(), 3))
        assertEquals(and(b, a, c), GoalTree.move(tree, listOf(0), emptyList(), 2))
        assertEquals(and(c, a, b), GoalTree.move(tree, listOf(2), emptyList(), 0))
    }

    @Test fun `a drop where the card already stands changes nothing`() {
        val tree = and(a, b, c)
        assertSame(tree, GoalTree.move(tree, listOf(1), emptyList(), 1))
        assertSame(tree, GoalTree.move(tree, listOf(1), emptyList(), 2))
    }

    @Test fun `move into another group, and out again`() {
        val tree = and(a, or(b, c))
        assertEquals(and(or(b, a, c)), GoalTree.move(tree, listOf(0), listOf(1), 1))
        assertEquals(and(a, or(c), b), GoalTree.move(tree, listOf(1, 0), emptyList(), 2))
        assertEquals(and(b, a, or(c)), GoalTree.move(tree, listOf(1, 0), emptyList(), 0))
    }

    @Test fun `moving the last card out of a group removes the group it leaves empty`() =
        assertEquals(and(a, b), GoalTree.move(and(a, or(b)), listOf(1, 0), emptyList(), 2))

    @Test fun `a group cannot be moved into itself`() {
        val tree = and(a, or(b, and(c, d)))
        assertSame(tree, GoalTree.move(tree, listOf(1), listOf(1, 1), 0))
        assertFalse(GoalTree.canMoveInto(listOf(1), listOf(1, 1)))
        assertTrue(GoalTree.canMoveInto(listOf(1, 1), listOf(1)))
    }

    @Test fun `shift is move up and move down, stopping at the ends`() {
        val tree = and(a, b, c)
        assertEquals(and(b, a, c), GoalTree.shift(tree, listOf(0), +1))
        assertEquals(and(a, c, b), GoalTree.shift(tree, listOf(2), -1))
        assertSame(tree, GoalTree.shift(tree, listOf(0), -1))
        assertFalse(GoalTree.canShift(tree, listOf(2), +1))
        assertTrue(GoalTree.canShift(tree, listOf(1), +1))
    }

    @Test fun `dropping one card onto another makes a group of the two where the target stood`() {
        assertEquals(and(or(b, a), c), GoalTree.combine(and(a, b, c), listOf(0), listOf(1), any = true))
        assertEquals(and(a, and(b, c)), GoalTree.combine(and(a, b, c), listOf(2), listOf(1), any = false))
    }

    @Test fun `dropping a nested card onto the root groups it with everything else`() =
        assertEquals(and(and(a, c), b), GoalTree.combine(and(a, b, c), listOf(1), emptyList(), any = false))

    @Test fun `a new condition dropped onto a card groups with it`() =
        assertEquals(and(a, or(b, d)), GoalTree.combineNew(and(a, b), listOf(1), d, any = true))

    @Test fun `out to the top level - into a root group, or beside a root that is one condition`() {
        assertEquals(and(a, or(c), b), GoalTree.moveToRoot(and(a, or(b, c)), listOf(1, 0)))
        val freq = GoalExpr.NumSubPeriodFrequency(3, SubPeriodUnit.Day, subGoal = a)
        val out = GoalTree.moveToRoot(freq, listOf(0)) as GoalExpr.And
        assertEquals(a, out.children[1])
        assertEquals(GoalExpr.NumCount(1, GoalPeriod.SubPeriod), (out.children[0] as GoalExpr.NumSubPeriodFrequency).subGoal)
    }

    @Test fun `move into offers every group but the card's own and those inside it`() {
        val tree = and(a, or(b, and(c, d)))
        assertEquals(listOf(emptyList<Int>(), listOf(1, 1)), GoalTree.groupsFor(tree, listOf(1, 0)))
        assertEquals(emptyList<List<Int>>(), GoalTree.groupsFor(tree, listOf(1)))
    }

    // ── Depth ───────────────────────────────────────────────────────────────

    @Test fun `depth counts groups and nested conditions, not a check's metric`() {
        assertEquals(1, GoalTree.depth(a))
        assertEquals(2, GoalTree.depth(and(a, b)))
        assertEquals(3, GoalTree.depth(and(a, GoalExpr.NumSubPeriodFrequency(3, SubPeriodUnit.Day, subGoal = b))))
        assertEquals(2, GoalTree.depth(and(GoalExpr.RawCheck(4, a), GoalExpr.ConstituentSat(5))))
    }

    // ── Nothing the engine reads is lost ────────────────────────────────────

    /** One of every node the engine has, with the parts the builder has no control for. */
    private val everything: GoalExpr = or(
        and(
            GoalExpr.BoolInPeriod(false, GoalPeriod.Reset),
            GoalExpr.BoolCount(true, 4, null),
            GoalExpr.BoolSubPeriodFrequency(
                true, 5, SubPeriodUnit.Day, subPeriodAnchor = "04:00", period = GoalPeriod.Rolling(168.0),
                excludeFilter = ExcludeFilter(daysOfWeek = listOf(0, 6), nthOccurrence = listOf(1, -1)),
            ),
        ),
        GoalExpr.NumLatest(10.5, "under", GoalPeriod.Fixed("MON,THU 06:30")),
        a,
        GoalExpr.NumCount(2, GoalPeriod.Rolling(36.0), NumericValueFilter.Between(1.0, 9.0)),
        c,
        GoalExpr.NumSubPeriodFrequency(
            2, SubPeriodUnit.Hours(6.0), period = GoalPeriod.Fixed("1,15 04:00"),
            subGoal = and(GoalExpr.NumSum(3.0, GoalPeriod.SubPeriod), GoalExpr.NumCount(1, GoalPeriod.SubPeriod, NumericValueFilter.Equals(2.0))),
        ),
        GoalExpr.StrCount(3, GoalPeriod.Reset, StringValueFilter.NotIn(listOf("skip", "rest"))),
        GoalExpr.StrLatestIs(listOf("run", "swim"), null),
        GoalExpr.StrSubPeriodFrequency(
            4, SubPeriodUnit.Week, period = GoalPeriod.Rolling(672.0),
            subGoal = GoalExpr.StrCount(1, GoalPeriod.SubPeriod, StringValueFilter.Is("run")),
        ),
        GoalExpr.StrSubPeriodFrequency(1, SubPeriodUnit.Month, subGoal = GoalExpr.StrLatestIs(listOf("done"), GoalPeriod.SubPeriod)),
        GoalExpr.ConstituentSat(12),
        GoalExpr.RawCheck(13, GoalExpr.NumAverage(1.0, "over", GoalPeriod.Reset)),
    )

    @Test fun `every node the engine has is read for editing and written back the same`() {
        val read = readableGoal(everything.toJson().toString())
        assertEquals(everything, read)
        assertEquals(everything, GoalExpr.fromJson(read!!.toJson()))
    }

    @Test fun `editing one card leaves every other part of a tree it did not make untouched`() {
        // The frequency's skipped slices and anchor have no control: they must ride through an edit of its count.
        val path = listOf(0, 2)
        val edited = GoalTree.update(everything, path) { (it as GoalExpr.BoolSubPeriodFrequency).copy(count = 6) }
        val freq = GoalTree.at(edited, path) as GoalExpr.BoolSubPeriodFrequency
        assertEquals(6, freq.count)
        assertEquals(listOf(1, -1), freq.excludeFilter!!.nthOccurrence)
        assertEquals("04:00", freq.subPeriodAnchor)
        assertEquals(GoalTree.walk(everything).size, GoalTree.walk(edited).size)
        assertEquals(everything, GoalTree.update(edited, path) { (it as GoalExpr.BoolSubPeriodFrequency).copy(count = 5) })
    }

    @Test fun `a goal with a part this build cannot read is not opened for editing`() {
        // fromJson skips the unknown child and returns the rest; saving the rest would delete it.
        val newer = JSONObject().put("op", "and").put("children", JSONArray()
            .put(a.toJson())
            .put(JSONObject().put("op", "somethingNewer").put("x", 1)))
        assertEquals("the engine still evaluates what it knows", and(a), GoalExpr.fromJson(newer))
        assertNull(readableGoal(newer.toString()))
        assertNull(readableGoal("{\"op\":\"somethingNewer\"}"))
        assertNull(readableGoal("not json"))
        assertNull(readableGoal(null))
    }

    @Test fun `the old ways of writing a filter and a sub-period are still read`() {
        val old = JSONObject("""{"op":"numCount","count":2,"valueFilter":{"over":5},"period":"rolling:24.0h"}""")
        assertEquals(GoalExpr.NumCount(2, GoalPeriod.Rolling(24.0), NumericValueFilter.Over(5.0)), readableGoal(old.toString()))
        val hours = JSONObject("""{"op":"boolSubPeriodFrequency","count":2,"subPeriodHours":12}""")
        assertEquals(SubPeriodUnit.Hours(12.0), (readableGoal(hours.toString()) as GoalExpr.BoolSubPeriodFrequency).subPeriod)
    }
}
