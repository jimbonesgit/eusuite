package com.eumeter.ui.goal

import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.GoalResult
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.SubPeriodUnit
import com.eumeter.ui.model.enrichPanels
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Goals as the record holds them: a simple goal's words and its tree, a
 * compound tile's rule, "met right now" asked of the tiles' own engine, and
 * the rows Manage goals lists. Also the catalogue's promise that a new
 * condition is valid the moment it is added.
 */
class GoalRecordTest {

    private val now = System.currentTimeMillis()

    private fun metric(id: Long, name: String, type: PanelInputType, config: String, unit: String? = null) =
        PanelMetric(id = id, name = name, inputType = type, config = config, unit = unit)

    private fun num(id: Long, v: Double, agoMin: Long = 1) = PanelEntry(id = id * 1000 + agoMin, metricId = id, timestamp = now - agoMin * 60_000L, valueNumeric = v)
    private fun yes(id: Long, b: Boolean, agoMin: Long = 1) = PanelEntry(id = id * 1000 + agoMin, metricId = id, timestamp = now - agoMin * 60_000L, valueBool = b)

    // ── The simple goal in words ────────────────────────────────────────────

    @Test fun `a simple goal reads as one sentence, with its window`() {
        fun w(type: PanelInputType, cfg: String, unit: String? = null) = SimpleGoal.words(type, cfg, unit)
        assertEquals("Total at least 8000 steps since 04:00.",
            w(PanelInputType.NUMERIC, """{"accumulate":true,"goalValue":8000,"goalDirection":"over","resetMode":"fixed","periodResetAnchor":"04:00"}""", "steps"))
        assertEquals("Latest value at most 70 kg.",
            w(PanelInputType.NUMERIC, """{"accumulate":false,"goalValue":70,"goalDirection":"under","goalCheckMode":"latest","resetMode":"none"}""", "kg"))
        assertEquals("Logged at least 3 times in the last 2 days.",
            w(PanelInputType.NUMERIC, """{"goalCount":3,"resetMode":"fixed","goalPeriodMode":"rolling","goalPeriodHours":48}"""))
        assertEquals("Total at least 45 min since 04:00.",
            w(PanelInputType.DURATION, """{"accumulate":true,"goalValue":2700,"resetMode":"fixed","periodResetAnchor":"04:00"}"""))
        assertEquals("A new highest value.", w(PanelInputType.NUMERIC, """{"goalType":"record-high"}"""))
        assertEquals("Logged at least twice since Monday 04:00.",
            w(PanelInputType.MULTIPLE_CHOICE, """{"satisfactionCount":2,"resetMode":"fixed","periodResetAnchor":"MON 04:00"}"""))
        assertEquals("Latest entry is No since 04:00.", w(PanelInputType.BOOLEAN, """{"goalValue":false,"resetMode":"fixed","periodResetAnchor":"04:00"}"""))
        assertEquals("Yes in at least 5 periods in the last week.",
            w(PanelInputType.BOOLEAN, """{"goalFrequencyCount":5,"resetMode":"fixed","goalPeriodMode":"rolling","goalPeriodHours":168}"""))
    }

    @Test fun `no goal has no words`() {
        assertNull(SimpleGoal.words(PanelInputType.NUMERIC, """{"accumulate":true}"""))
        assertNull(SimpleGoal.words(PanelInputType.BOOLEAN, """{"resetMode":"fixed"}"""))
        assertNull(SimpleGoal.words(PanelInputType.STRING, null))
        assertNull(SimpleGoal.words(PanelInputType.NOTE, """{"goalCount":3}"""))
    }

    // ── "Build on this": the simple goal as a tree ──────────────────────────

    @Test fun `a simple goal becomes the tree that says the same, with its window made explicit`() {
        assertEquals(GoalExpr.NumSum(8000.0, GoalPeriod.Reset),
            SimpleGoal.asExpr(PanelInputType.NUMERIC, """{"accumulate":true,"goalValue":8000,"resetMode":"fixed"}"""))
        assertEquals(GoalExpr.NumLatest(70.0, "under", GoalPeriod.Rolling(48.0)),
            SimpleGoal.asExpr(PanelInputType.NUMERIC, """{"accumulate":false,"goalValue":70,"goalDirection":"under","goalPeriodMode":"rolling","goalPeriodHours":48}"""))
        assertEquals(GoalExpr.StrCount(2, GoalPeriod.Fixed("MON 04:00")),
            SimpleGoal.asExpr(PanelInputType.STRING, """{"satisfactionCount":2,"goalPeriodMode":"fixed","goalPeriodAnchor":"MON 04:00"}"""))
        assertEquals(GoalExpr.BoolInPeriod(false, GoalPeriod.Reset), SimpleGoal.asExpr(PanelInputType.BOOLEAN, """{"goalValue":false}"""))
        assertEquals(
            GoalExpr.BoolSubPeriodFrequency(true, 5, SubPeriodUnit.Day, period = GoalPeriod.Rolling(168.0)),
            SimpleGoal.asExpr(PanelInputType.BOOLEAN, """{"goalFrequencyCount":5,"resetMode":"fixed","periodResetAnchor":"04:00","goalPeriodMode":"rolling","goalPeriodHours":168}"""),
        )
    }

    @Test fun `what the tree cannot say is not offered as if it could`() {
        assertNull("a record to beat", SimpleGoal.asExpr(PanelInputType.NUMERIC, """{"goalType":"record-high"}"""))
        assertNull("a total to stay under", SimpleGoal.asExpr(PanelInputType.NUMERIC, """{"accumulate":true,"goalValue":2000,"goalDirection":"under"}"""))
        assertNull("periods that are not days", SimpleGoal.asExpr(PanelInputType.BOOLEAN, """{"goalFrequencyCount":2,"resetMode":"fixed","periodResetAnchor":"MON 04:00"}"""))
        assertNull(SimpleGoal.asExpr(PanelInputType.NUMERIC, """{"accumulate":true}"""))
    }

    @Test fun `the tree built on a simple goal is met when the simple goal is`() {
        val cfg = """{"accumulate":true,"goalValue":10,"goalDirection":"over","resetMode":"none","entryBehavior":"timestamped"}"""
        val m = metric(1, "Water", PanelInputType.NUMERIC, cfg)
        val expr = SimpleGoal.asExpr(m.inputType, m.config)!!
        for (entries in listOf(listOf(num(1, 4.0, 3)), listOf(num(1, 4.0, 3), num(1, 6.0, 2)))) {
            val simple = GoalNow.ofMetric(m, entries, null, now)!!
            val built = GoalNow.ofMetric(m, entries, expr, now)!!
            assertEquals(simple.met, built.met)
            assertEquals(simple.saturation, built.saturation, 0.001f)
        }
    }

    // ── Met right now, from the tiles' own engine ───────────────────────────

    @Test fun `a candidate goal is judged on the metric's entries without being saved`() {
        val m = metric(1, "Steps", PanelInputType.NUMERIC, """{"accumulate":true,"resetMode":"none"}""")
        val entries = listOf(num(1, 3000.0, 5), num(1, 3000.0, 2))
        assertNull("no goal, nothing to say", GoalNow.ofMetric(m, entries, null, now))
        val half = GoalNow.ofMetric(m, entries, GoalExpr.NumSum(12000.0, GoalPeriod.Rolling(24.0)), now)!!
        assertFalse(half.met)
        assertEquals(0.5f, half.saturation, 0.001f)
        assertTrue(GoalNow.ofMetric(m, entries, GoalExpr.NumCount(2, GoalPeriod.Rolling(24.0)), now)!!.met)
        assertEquals("the stored config is never touched", """{"accumulate":true,"resetMode":"none"}""", m.config)
    }

    private fun morning(display: String = "{}"): Pair<PanelWithContent, List<PanelEntry>> {
        val meditate = metric(10, "Meditate", PanelInputType.BOOLEAN, """{"goalValue":true,"resetMode":"none","entryBehavior":"until-changed"}""")
        val water = metric(11, "Water", PanelInputType.NUMERIC, """{"accumulate":true,"goalValue":1500,"resetMode":"none"}""", unit = "ml")
        val tile = PanelWithContent(PanelBox(7, 0, 0, 2, 1, displayConfig = display), listOf(meditate, water), metricPositions = mapOf(10L to 0, 11L to 1))
        return tile to listOf(yes(10, true), num(11, 500.0))
    }

    @Test fun `a tile's candidate goal is judged over its metrics`() {
        val (tile, entries) = morning()
        val rule = GoalNow.ofTile(tile, entries, null, now)!!
        assertFalse("all of: water is short", rule.met)
        val either = GoalExpr.Or(listOf(GoalExpr.ConstituentSat(10), GoalExpr.ConstituentSat(11)))
        assertTrue(GoalNow.ofTile(tile, entries, either, now)!!.met)
        val check = GoalExpr.RawCheck(11, GoalExpr.NumSum(1000.0, GoalPeriod.Rolling(24.0)))
        assertEquals(0.5f, GoalNow.ofTile(tile, entries, check, now)!!.saturation, 0.001f)
    }

    @Test fun `a tile with a built goal is drawn by it, a tile without one as before`() {
        val (plain, entries) = morning()
        val either = GoalExpr.Or(listOf(GoalExpr.ConstituentSat(10), GoalExpr.ConstituentSat(11)))
        val built = plain.copy(panel = plain.panel.copy(displayConfig = withStoredGoal("{}", either, PANEL_GOAL_KEY)))
        val enriched = enrichPanels(listOf(plain, built), entries, now)

        val drawn = enriched.followingTileGoals()
        assertEquals("no built goal: untouched", enriched[0], drawn[0])
        assertFalse("the engine leaves the rule's answer in place", enriched[1].compoundSatisfied)
        assertTrue("the built goal is what the tile shows", drawn[1].compoundSatisfied)
        assertEquals(1f, drawn[1].compoundSaturation, 0.001f)
    }

    // ── A compound tile's rule ──────────────────────────────────────────────

    @Test fun `a tile's rule in words and as a tree`() {
        val (all, _) = morning()
        assertEquals("Meditate goal met and Water goal met.", TileRule.words(all))
        assertEquals(GoalExpr.And(listOf(GoalExpr.ConstituentSat(10), GoalExpr.ConstituentSat(11))), TileRule.asExpr(all))

        val (any, _) = morning("""{"satisfactionMode":"any"}""")
        assertEquals("Meditate goal met or Water goal met.", TileRule.words(any))

        val (custom, _) = morning("""{"satisfactionMode":"custom","satisfactionRule":{"op":"or","children":[{"metric":11},{"op":"and","children":[{"metric":10}]}]}}""")
        assertEquals(GoalExpr.Or(listOf(GoalExpr.ConstituentSat(11), GoalExpr.And(listOf(GoalExpr.ConstituentSat(10))))), TileRule.asExpr(custom))

        val (always, _) = morning("""{"satisfactionMode":"always-true"}""")
        assertEquals("Always shown as met.", TileRule.words(always))
        assertNull(TileRule.asExpr(always))
    }

    // ── Config helpers ──────────────────────────────────────────────────────

    @Test fun `setting and clearing a built goal leaves every other key alone`() {
        val cfg = """{"accumulate":true,"goalValue":5,"somethingNewer":{"x":1}}"""
        val expr = GoalExpr.NumSum(8.0, GoalPeriod.Reset)
        val set = withStoredGoal(cfg, expr)
        assertEquals(expr, readableGoal(storedGoalJson(set)))
        assertEquals(1, JSONObject(set).getJSONObject("somethingNewer").getInt("x"))
        val cleared = JSONObject(withStoredGoal(set, null))
        assertFalse(cleared.has(GOAL_KEY))
        assertEquals(5, cleared.getInt("goalValue"))
        assertNull(storedGoalJson(cleared.toString()))
    }

    // ── Manage goals ────────────────────────────────────────────────────────

    @Test fun `every goal in the record is a row, in the order things live`() {
        val (tile, tileEntries) = morning("""{"panelName":"Morning"}""")
        val steps = metric(1, "Steps", PanelInputType.NUMERIC,
            withStoredGoal("""{"accumulate":true,"resetMode":"none"}""", GoalExpr.NumSum(5000.0, GoalPeriod.Rolling(24.0))), unit = "steps")
        val mood = metric(2, "Mood", PanelInputType.STRING, """{"resetMode":"none"}""")
        val record = metric(3, "Lift", PanelInputType.NUMERIC, """{"goalType":"record-high","resetMode":"none"}""")
        val loose = metric(4, "Read", PanelInputType.BOOLEAN, """{"goalValue":true,"resetMode":"none","entryBehavior":"until-changed"}""")
        fun single(id: Long, m: PanelMetric) = PanelWithContent(PanelBox(id, 0, 0), listOf(m), metricPositions = mapOf(m.id to 0))
        val entries = tileEntries + listOf(num(1, 6000.0))
        val enriched = enrichPanels(listOf(single(20, steps), single(21, mood), tile, single(22, record), single(-1, loose)), entries, now)
        val places = listOf("Home · page 1", "Home · page 1", "Home · page 1", "Health", "No tile")

        val rows = goalRows(enriched.zip(places))

        assertEquals(listOf("Steps", "Morning", "Meditate", "Water", "Lift", "Read"), rows.map { it.name })
        assertEquals(
            listOf(GoalRowKind.BUILT, GoalRowKind.TILE_RULE, GoalRowKind.SIMPLE, GoalRowKind.SIMPLE, GoalRowKind.SIMPLE, GoalRowKind.SIMPLE),
            rows.map { it.kind },
        )
        assertEquals("Total at least 5000 steps in the last day.", rows[0].words)
        assertEquals(true, rows[0].met)
        assertEquals("Meditate goal met and Water goal met.", rows[1].words)
        assertEquals(false, rows[1].met)
        assertTrue(rows[1].canBuildOn)
        assertEquals(true, rows[2].met)
        assertEquals(false, rows[3].met)
        assertNull("the engine does not judge a record to beat, so no claim is made", rows[4].met)
        assertFalse(rows[4].canBuildOn)
        assertEquals("No tile", rows[5].place)
        assertEquals(rows.indices.toList(), rows.map { it.order })
        assertEquals("a metric with no goal is not listed", 0, rows.count { it.name == "Mood" })
    }

    @Test fun `a metric on two tiles is one row, and a goal this build cannot read is listed but not opened`() {
        val newer = """{"resetMode":"none","goalExpr":{"op":"and","children":[{"op":"numSum","target":5},{"op":"somethingNewer"}]}}"""
        val m = metric(1, "Steps", PanelInputType.NUMERIC, newer)
        fun single(id: Long) = PanelWithContent(PanelBox(id, 0, 0), listOf(m), metricPositions = mapOf(1L to 0))
        val rows = goalRows(enrichPanels(listOf(single(20), single(21)), emptyList(), now).map { it to "Home · page 1" })
        assertEquals(1, rows.size)
        assertTrue(rows[0].unreadable)
        assertEquals(GoalRowKind.BUILT, rows[0].kind)
    }

    // ── The shelf ───────────────────────────────────────────────────────────

    private val owners = listOf(
        GoalOwner("Steps", GoalMetricInfo(1, "Steps", PanelInputType.NUMERIC)),
        GoalOwner("Gym", GoalMetricInfo(2, "Gym", PanelInputType.BOOLEAN)),
        GoalOwner("Mood", GoalMetricInfo(3, "Mood", PanelInputType.MULTIPLE_CHOICE, options = listOf("good", "low"))),
        GoalOwner("Morning", null, listOf(GoalMetricInfo(10, "Meditate", PanelInputType.BOOLEAN), GoalMetricInfo(11, "Water", PanelInputType.NUMERIC))),
    )

    @Test fun `every kind of condition is on every shelf, the owner's own group first`() {
        for (o in owners) {
            val shelf = GoalAtoms.shelf(o)
            assertEquals(GoalAtoms.homeGroup(o.owner?.type), shelf.first().first)
            val kinds = shelf.flatMap { it.second }.toSet()
            val leaves = GoalAtomKind.entries.filter { it.group != GoalShelfGroup.MEMBERS }
            assertTrue("nothing is withheld by the metric's type: ${o.title}", kinds.containsAll(leaves))
            assertEquals("a tile's leaves only where the engine computes them", o.compound, GoalAtomKind.MEMBER_GOAL in kinds)
        }
    }

    @Test fun `a new condition of every kind is valid at once and survives storage`() {
        for (o in owners) for (kind in GoalAtoms.shelf(o).flatMap { it.second }) {
            val made = GoalAtoms.make(kind, o)
            assertEquals(kind, GoalAtomKind.of(made))
            assertEquals("$kind for ${o.title}", made, readableGoal(made.toJson().toString()))
            // Valid: the engine gives an answer for it on no entries at all, without throwing.
            val judged: GoalResult? = if (o.compound) {
                val tile = PanelWithContent(PanelBox(7, 0, 0), o.members.map { metric(it.id, it.name, it.type, """{"resetMode":"none"}""") })
                GoalNow.ofTile(tile, emptyList(), made, now)
            } else GoalNow.ofMetric(metric(o.owner!!.id, o.title, o.owner!!.type, """{"resetMode":"none"}"""), emptyList(), made, now)
            assertNotNull("$kind for ${o.title}", judged)
        }
    }

    @Test fun `a choice metric's answer condition starts on its first option`() {
        val made = GoalAtoms.make(GoalAtomKind.STR_LATEST, owners[2]) as GoalExpr.StrLatestIs
        assertEquals(listOf("good"), made.values)
        assertNull(GoalAtoms.note(made, owners[2]))
        assertNotNull("free text has nothing to start on, and says so", GoalAtoms.note(GoalAtoms.make(GoalAtomKind.STR_LATEST, owners[0]), owners[0]))
    }

    @Test fun `changing a condition's kind keeps its period and count`() {
        val from = GoalExpr.NumCount(4, GoalPeriod.Fixed("MON 04:00"))
        val to = GoalAtoms.convert(from, GoalAtomKind.STR_COUNT, owners[0], owners[0].owner, inSubPeriod = false)
        assertEquals(GoalExpr.StrCount(4, GoalPeriod.Fixed("MON 04:00")), to)
        assertEquals(from, GoalAtoms.convert(from, GoalAtomKind.NUM_COUNT, owners[0], owners[0].owner, false))
    }

    @Test fun `the starter - a metric's plainest condition, a tile's rule as it stands`() {
        assertEquals(GoalExpr.NumCount(1, GoalPeriod.Reset), GoalAtoms.starter(owners[0]))
        assertEquals(GoalExpr.BoolInPeriod(true, GoalPeriod.Reset), GoalAtoms.starter(owners[1]))
        assertEquals(GoalExpr.And(listOf(GoalExpr.ConstituentSat(10), GoalExpr.ConstituentSat(11))), GoalAtoms.starter(owners[3]))
    }

    @Test fun `anchors are taken apart and put back in the reset period's own grammar`() {
        for (text in listOf("04:00", "MON 04:00", "MON,THU 06:30", "1 04:00", "1,15 23:59")) assertEquals(text, GoalAnchor.parse(text)!!.text())
        assertNull(GoalAnchor.parse("whenever"))
        assertNull(GoalAnchor.parse("MON 4am"))
        assertEquals("MON,SAT 04:00", GoalAnchor(GoalAnchor.Every.WEEK, weekdays = listOf("SAT", "MON")).text())
    }
}
