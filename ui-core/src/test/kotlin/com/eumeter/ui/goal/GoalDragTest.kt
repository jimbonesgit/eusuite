package com.eumeter.ui.goal

import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.SubPeriodUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where a carried card lands, decided from the cards' places alone (the
 * builder's drag and drop, docs/GOAL_LOGIC_SPEC.md Part 10), and what the
 * landing does to the tree.
 */
class GoalDragTest {

    private val a = GoalExpr.NumSum(1.0, GoalPeriod.Reset)
    private val b = GoalExpr.NumCount(2, GoalPeriod.Reset)
    private val c = GoalExpr.NumLatest(3.0, "over", GoalPeriod.Reset)
    private val d = GoalExpr.NumAverage(4.0, "over", GoalPeriod.Reset)
    private val steps = GoalOwner("Steps", GoalMetricInfo(1, "Steps", PanelInputType.NUMERIC))

    // All of [ a, Any of [ b, c ], d ] laid out as the builder lays it out: a column of cards, 100 high.
    private val tree = GoalExpr.And(listOf(a, GoalExpr.Or(listOf(b, c)), d))
    private val boxes = listOf(
        GoalBox(emptyList(), 0f, 0f, 400f, 700f, isGroup = true, inGroup = false),
        GoalBox(listOf(0), 10f, 50f, 390f, 150f, isGroup = false, inGroup = true),
        GoalBox(listOf(1), 10f, 160f, 390f, 520f, isGroup = true, inGroup = true),
        GoalBox(listOf(1, 0), 20f, 210f, 380f, 310f, isGroup = false, inGroup = true),
        GoalBox(listOf(1, 1), 20f, 320f, 380f, 420f, isGroup = false, inGroup = true),
        GoalBox(listOf(2), 10f, 530f, 390f, 630f, isGroup = false, inGroup = true),
    )

    private fun drop(x: Float, y: Float, source: GoalPath?) = resolveDrop(boxes, x, y, source)

    @Test fun `the top and bottom of a card mean before and after it, the middle means onto it`() {
        assertEquals(GoalDrop.Into(emptyList(), 0), drop(200f, 55f, listOf(2)))
        assertEquals(GoalDrop.Onto(listOf(0)), drop(200f, 100f, listOf(2)))
        assertEquals(GoalDrop.Into(emptyList(), 1), drop(200f, 145f, listOf(2)))
    }

    @Test fun `the innermost card under the pointer is the one meant`() {
        assertEquals(GoalDrop.Into(listOf(1), 0), drop(200f, 215f, listOf(0)))
        assertEquals(GoalDrop.Onto(listOf(1, 1)), drop(200f, 370f, listOf(0)))
    }

    @Test fun `a group's own space puts the card between its children by where the pointer is`() {
        assertEquals("above the first", GoalDrop.Into(listOf(1), 0), drop(200f, 180f, listOf(0)))
        assertEquals("in the gap", GoalDrop.Into(listOf(1), 1), drop(200f, 315f, listOf(0)))
        assertEquals("under the last", GoalDrop.Into(listOf(1), 2), drop(200f, 500f, listOf(0)))
        assertEquals("the root's gap", GoalDrop.Into(emptyList(), 2), drop(200f, 525f, listOf(0)))
    }

    @Test fun `outside every card is the top level`() = assertEquals(GoalDrop.Root, drop(200f, 900f, listOf(1, 0)))

    @Test fun `a card cannot be dropped on itself or inside itself`() {
        assertNull(drop(200f, 100f, listOf(0)))
        assertNull("a group over its own child", drop(200f, 260f, listOf(1)))
        assertEquals("a new condition can go anywhere", GoalDrop.Onto(listOf(1, 0)), drop(200f, 260f, null))
    }

    @Test fun `a card that stands alone or in a holder's place can only be dropped onto`() {
        val alone = listOf(GoalBox(emptyList(), 0f, 0f, 400f, 100f, isGroup = false, inGroup = false))
        assertEquals(GoalDrop.Onto(emptyList()), resolveDrop(alone, 200f, 5f, null))
    }

    // ── What a landing does ─────────────────────────────────────────────────

    @Test fun `reorder within a group, into another group, and out to the top level`() {
        val card = GoalCarried.Card(listOf(2), "d")
        assertEquals(GoalExpr.And(listOf(d, a, GoalExpr.Or(listOf(b, c)))), applyDrop(tree, card, GoalDrop.Into(emptyList(), 0), steps))
        assertEquals(GoalExpr.And(listOf(a, GoalExpr.Or(listOf(b, d, c)))), applyDrop(tree, card, GoalDrop.Into(listOf(1), 1), steps))
        assertEquals(
            // The group it left keeps what is still in it.
            GoalExpr.And(listOf(a, GoalExpr.Or(listOf(c)), d, b)),
            applyDrop(tree, GoalCarried.Card(listOf(1, 0), "b"), GoalDrop.Root, steps),
        )
    }

    @Test fun `onto another card makes the two a group, of the kind then chosen`() {
        val card = GoalCarried.Card(listOf(2), "d")
        assertEquals(GoalExpr.And(listOf(GoalExpr.Or(listOf(a, d)), GoalExpr.Or(listOf(b, c)))), applyDrop(tree, card, GoalDrop.Onto(listOf(0)), steps, any = true))
        assertEquals(GoalExpr.And(listOf(GoalExpr.And(listOf(a, d)), GoalExpr.Or(listOf(b, c)))), applyDrop(tree, card, GoalDrop.Onto(listOf(0)), steps, any = false))
    }

    @Test fun `a condition from the shelf lands the same ways, and on nothing becomes the goal`() {
        val fresh = GoalCarried.New(GoalAtomKind.NUM_AVERAGE, null, "Average")
        val made = GoalAtoms.make(GoalAtomKind.NUM_AVERAGE, steps)
        assertEquals(made, applyDrop(null, fresh, GoalDrop.Root, steps))
        assertEquals(GoalExpr.And(listOf(a, made)), applyDrop(a, fresh, GoalDrop.Root, steps))
        assertEquals(GoalExpr.And(listOf(a, GoalExpr.Or(listOf(made, b, c)), d)), applyDrop(tree, fresh, GoalDrop.Into(listOf(1), 0), steps))
        assertEquals(GoalExpr.Or(listOf(a, made)), applyDrop(a, fresh, GoalDrop.Onto(emptyList()), steps, any = true))
    }

    @Test fun `a condition put inside an on-each-day is judged within that day`() {
        val each = GoalExpr.NumSubPeriodFrequency(3, SubPeriodUnit.Day, period = GoalPeriod.Rolling(168.0), subGoal = GoalExpr.And(listOf(GoalExpr.NumSum(5.0, GoalPeriod.SubPeriod))))
        assertEquals(SubPeriodUnit.Day, contextAt(each, listOf(0)).inSub)
        assertNull(contextAt(each, listOf(0)).aboutId)
        val landed = applyDrop(each, GoalCarried.New(GoalAtomKind.NUM_COUNT, null, "n"), GoalDrop.Into(listOf(0), 1), steps) as GoalExpr.NumSubPeriodFrequency
        assertEquals(GoalExpr.NumCount(1, GoalPeriod.SubPeriod), (landed.subGoal as GoalExpr.And).children[1])
    }

    // ── A compound tile ─────────────────────────────────────────────────────

    private val tile = GoalOwner(
        "Morning", owner = null,
        members = listOf(GoalMetricInfo(10, "Meditate", PanelInputType.BOOLEAN), GoalMetricInfo(11, "Water", PanelInputType.NUMERIC)),
    )

    @Test fun `in a tile a bare condition arrives as a check on the member of its kind`() {
        val made = newCondition(GoalAtomKind.NUM_SUM, tile, GoalContext())
        assertEquals(GoalExpr.RawCheck(11, GoalExpr.NumSum(1.0, GoalPeriod.Fixed("04:00"))), made)
        assertEquals(10L, (newCondition(GoalAtomKind.BOOL_COUNT, tile, GoalContext()) as GoalExpr.RawCheck).metricId)
        assertEquals("no member of that kind: the first", 10L, (newCondition(GoalAtomKind.STR_COUNT, tile, GoalContext()) as GoalExpr.RawCheck).metricId)
    }

    @Test fun `inside a check it is a plain condition about that check's metric`() {
        val root = GoalExpr.RawCheck(11, GoalExpr.And(listOf(GoalExpr.NumCount(1, GoalPeriod.Fixed("04:00")))))
        assertEquals(11L, contextAt(root, listOf(0)).aboutId)
        assertEquals(GoalExpr.NumSum(1.0, GoalPeriod.Fixed("04:00")), newCondition(GoalAtomKind.NUM_SUM, tile, contextAt(root, listOf(0))))
    }

    @Test fun `a tile's shelf lists its metrics in the tile's order, each with its goal and a check`() {
        val shelf = goalShelfItems(tile)
        assertEquals(GoalShelfGroup.MEMBERS, shelf.first().first)
        assertEquals(
            listOf("Meditate: its own goal", "Meditate: a check", "Water: its own goal", "Water: a check"),
            shelf.first().second.map { it.label },
        )
        val all = shelf.flatMap { it.second }
        assertEquals("every row has its own key", all.size, all.map { it.key }.toSet().size)
        assertEquals(all.indices.toList(), all.map { it.order })
        assertTrue(all.all { it.detail.isNotBlank() })
        assertEquals(GoalExpr.ConstituentSat(11), newCondition(GoalAtomKind.MEMBER_GOAL, tile, GoalContext(), tile.members[1]))
    }
}
