package com.eumeter.ui.goal

import com.eumeter.ui.model.ExcludeFilter
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.StringValueFilter
import com.eumeter.ui.model.SubPeriodUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The plain-English line (docs/GOAL_LOGIC_SPEC.md Part 10): what the person
 * reads to know what their goal now means. The words are the interface, so
 * they are pinned word for word.
 */
class GoalEnglishTest {

    private val steps = GoalOwner("Steps", GoalMetricInfo(1, "Steps", PanelInputType.NUMERIC, unit = "steps"))
    private val gym = GoalOwner("Gym", GoalMetricInfo(2, "Gym", PanelInputType.BOOLEAN))
    private val mood = GoalOwner("Mood", GoalMetricInfo(3, "Mood", PanelInputType.MULTIPLE_CHOICE, options = listOf("good", "flat", "low")))
    private val focus = GoalOwner("Focus", GoalMetricInfo(4, "Focus", PanelInputType.DURATION))
    private val tile = GoalOwner(
        "Morning", owner = null,
        members = listOf(GoalMetricInfo(10, "Meditate", PanelInputType.BOOLEAN), GoalMetricInfo(11, "Water", PanelInputType.NUMERIC, unit = "ml")),
    )

    private fun say(e: GoalExpr, o: GoalOwner = steps) = GoalEnglish.sentence(e, o)

    // ── One condition ───────────────────────────────────────────────────────

    @Test fun `yes-no conditions`() {
        assertEquals("Latest entry is Yes this period.", say(GoalExpr.BoolInPeriod(true, GoalPeriod.Reset), gym))
        assertEquals("Logged No at least 3 times in the last week.", say(GoalExpr.BoolCount(false, 3, GoalPeriod.Rolling(168.0)), gym))
        assertEquals(
            "Yes on at least 5 days in the last week, not counting Saturdays and Sundays.",
            say(GoalExpr.BoolSubPeriodFrequency(true, 5, SubPeriodUnit.Day, period = GoalPeriod.Rolling(168.0), excludeFilter = ExcludeFilter(listOf(0, 6))), gym),
        )
    }

    @Test fun `number conditions carry the metric's unit`() {
        assertEquals("Latest value at most 70 steps this period.", say(GoalExpr.NumLatest(70.0, "under", GoalPeriod.Reset)))
        assertEquals("Total at least 8000 steps since 04:00.", say(GoalExpr.NumSum(8000.0, GoalPeriod.Fixed("04:00"))))
        assertEquals("Average at least 7.5 steps in the last 2 weeks.", say(GoalExpr.NumAverage(7.5, "over", GoalPeriod.Rolling(336.0))))
        assertEquals(
            "Logged at least twice in the last 36 hours, counting only values over 100 steps.",
            say(GoalExpr.NumCount(2, GoalPeriod.Rolling(36.0), NumericValueFilter.Over(100.0))),
        )
        assertEquals(
            "Logged at least once this period, counting only values from 1 to 9 steps.",
            say(GoalExpr.NumCount(1, GoalPeriod.Reset, NumericValueFilter.Between(1.0, 9.0))),
        )
    }

    @Test fun `a duration is read in minutes though it is stored in seconds`() =
        assertEquals("Total at least 45 min this period.", say(GoalExpr.NumSum(2700.0, GoalPeriod.Reset), focus))

    @Test fun `answer conditions quote the answers`() {
        assertEquals("Latest entry is “good” or “flat” this period.", say(GoalExpr.StrLatestIs(listOf("good", "flat"), GoalPeriod.Reset), mood))
        assertEquals("Latest entry is (no answer chosen) this period.", say(GoalExpr.StrLatestIs(emptyList(), GoalPeriod.Reset), mood))
        assertEquals(
            "Logged at least 4 times since Monday 04:00, counting everything but “low”.",
            say(GoalExpr.StrCount(4, GoalPeriod.Fixed("MON 04:00"), StringValueFilter.Not("low")), mood),
        )
        assertEquals(
            "Logged at least once this period, counting only “good” or “flat”.",
            say(GoalExpr.StrCount(1, GoalPeriod.Reset, StringValueFilter.In(listOf("good", "flat"))), mood),
        )
    }

    // ── Periods ─────────────────────────────────────────────────────────────

    @Test fun `periods read as what they are`() {
        fun p(period: GoalPeriod?, o: GoalOwner = steps) = GoalEnglish.periodWords(period, o)
        assertEquals("this period", p(GoalPeriod.Reset))
        assertEquals("in the goal window", p(null))
        assertEquals("in the last hour", p(GoalPeriod.Rolling(1.0)))
        assertEquals("in the last day", p(GoalPeriod.Rolling(24.0)))
        assertEquals("in the last 2.5 hours", p(GoalPeriod.Rolling(2.5)))
        assertEquals("since Monday or Thursday 06:30", p(GoalPeriod.Fixed("MON,THU 06:30")))
        assertEquals("since the 1st or 15th, 04:00", p(GoalPeriod.Fixed("1,15 04:00")))
        assertEquals("an anchor outside the grammar is shown as written", "since whenever", p(GoalPeriod.Fixed("whenever")))
    }

    @Test fun `a compound tile has no period of its own, and the words say so`() {
        assertEquals("over all time", GoalEnglish.periodWords(GoalPeriod.Reset, tile))
        assertEquals("in the last 24 hours", GoalEnglish.periodWords(null, tile))
    }

    // ── Groups and nesting: one sentence up to depth 3 ──────────────────────

    @Test fun `all of and any of join with and, or`() {
        val avg = GoalExpr.NumAverage(7.0, "over", GoalPeriod.Rolling(168.0))
        val n = GoalExpr.NumCount(5, GoalPeriod.Rolling(168.0))
        assertEquals("Average at least 7 steps in the last week and logged at least 5 times in the last week.", say(GoalExpr.And(listOf(avg, n))))
        assertEquals("Average at least 7 steps in the last week or logged at least 5 times in the last week.", say(GoalExpr.Or(listOf(avg, n))))
    }

    @Test fun `a group inside a group is bracketed so it cannot be misread`() {
        val x = GoalExpr.NumSum(1.0, GoalPeriod.Reset)
        val y = GoalExpr.NumCount(2, GoalPeriod.Reset)
        val z = GoalExpr.NumLatest(3.0, "over", GoalPeriod.Reset)
        val words = GoalEnglish.words(GoalExpr.And(listOf(x, GoalExpr.Or(listOf(y, z)))), steps)
        assertEquals(
            "Total at least 1 steps this period and (logged at least twice this period or latest value at least 3 steps this period).",
            words.sentence,
        )
        assertNull("depth 3 is still one sentence", words.outline)
        assertNull(words.advice)
    }

    @Test fun `a frequency names its slice inside`() {
        val e = GoalExpr.NumSubPeriodFrequency(
            3, SubPeriodUnit.Day, period = GoalPeriod.Rolling(168.0), excludeFilter = ExcludeFilter(listOf(0)),
            subGoal = GoalExpr.NumSum(8000.0, GoalPeriod.SubPeriod),
        )
        assertEquals("On at least 3 days in the last week, not counting Sundays: total at least 8000 steps that day.", say(e))
        val blocks = GoalExpr.StrSubPeriodFrequency(2, SubPeriodUnit.Hours(6.0), period = GoalPeriod.Reset, subGoal = GoalExpr.StrCount(1, GoalPeriod.SubPeriod))
        assertEquals("On at least 2 6-hour blocks this period: logged at least once that 6-hour block.", say(blocks, mood))
    }

    @Test fun `slices skipped by position have no control but are still said`() {
        val e = GoalExpr.BoolSubPeriodFrequency(true, 1, SubPeriodUnit.Week, period = GoalPeriod.Reset, excludeFilter = ExcludeFilter(nthOccurrence = listOf(1, -1, -2)))
        assertEquals("Yes on at least 1 week this period, not counting the 1st, the last and the 2nd from last.", say(e, gym))
    }

    // ── Past depth 3: an outline ────────────────────────────────────────────

    @Test fun `past three levels the goal is an outline, indented as the tree is`() {
        val deep = GoalExpr.And(listOf(
            GoalExpr.NumSum(1.0, GoalPeriod.Reset),
            GoalExpr.NumSubPeriodFrequency(
                3, SubPeriodUnit.Day, period = GoalPeriod.Rolling(168.0),
                subGoal = GoalExpr.Or(listOf(GoalExpr.NumSum(2.0, GoalPeriod.SubPeriod), GoalExpr.NumCount(4, GoalPeriod.SubPeriod))),
            ),
        ))
        val words = GoalEnglish.words(deep, steps)
        assertEquals(4, GoalTree.depth(deep))
        assertEquals(
            listOf(
                GoalLine(0, "All of:"),
                GoalLine(1, "Total at least 1 steps this period"),
                GoalLine(1, "On at least 3 days in the last week:"),
                GoalLine(2, "Any of:"),
                GoalLine(3, "Total at least 2 steps that day"),
                GoalLine(3, "Logged at least 4 times that day"),
            ),
            words.outline,
        )
        assertTrue("the one sentence is always there too, for a list row", words.sentence.startsWith("Total at least 1 steps this period and on at least 3 days"))
        assertNull("four levels is not yet worth a word of advice", words.advice)
    }

    @Test fun `past five levels there is advice, never a refusal`() {
        var e: GoalExpr = GoalExpr.NumSum(1.0, GoalPeriod.Reset)
        repeat(5) { e = GoalExpr.And(listOf(e)) }
        val words = GoalEnglish.words(e, steps)
        assertNotNull(words.advice)
        assertNotNull(words.outline)
    }

    @Test fun `no goal says so`() = assertEquals("No goal yet.", GoalEnglish.words(null, steps).sentence)

    // ── A compound tile's goal ──────────────────────────────────────────────

    @Test fun `a tile's goal names its metrics`() {
        val e = GoalExpr.And(listOf(
            GoalExpr.ConstituentSat(10),
            GoalExpr.RawCheck(11, GoalExpr.NumSum(1500.0, GoalPeriod.Fixed("04:00"))),
        ))
        assertEquals("Meditate goal met and Water: total at least 1500 ml since 04:00.", say(e, tile))
    }

    @Test fun `a metric that left the tile is said to be gone, not shown as a number`() =
        assertEquals("A metric no longer here goal met.", say(GoalExpr.ConstituentSat(99), tile))

    @Test fun `a card's own label does not repeat what is inside it`() {
        assertEquals("All of 2", GoalEnglish.label(GoalExpr.And(listOf(GoalExpr.ConstituentSat(10), GoalExpr.ConstituentSat(11))), tile))
        assertEquals("Total at least 8000 steps this period", GoalEnglish.label(GoalExpr.NumSum(8000.0, GoalPeriod.Reset), steps))
    }
}
