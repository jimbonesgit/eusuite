package com.eumeter.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.goal.GoalAtoms
import com.eumeter.ui.goal.GoalBuilder
import com.eumeter.ui.goal.GoalDragState
import com.eumeter.ui.goal.GoalDrop
import com.eumeter.ui.goal.GoalField
import com.eumeter.ui.goal.GoalMetricInfo
import com.eumeter.ui.goal.GoalNow
import com.eumeter.ui.goal.GoalOwner
import com.eumeter.ui.goal.GoalPath
import com.eumeter.ui.goal.ManageGoalsList
import com.eumeter.ui.goal.goalOwnerOf
import com.eumeter.ui.goal.goalRows
import com.eumeter.ui.goal.withStoredGoal
import com.eumeter.ui.model.ExcludeFilter
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.SubPeriodUnit
import com.eumeter.ui.model.enrichPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The goal builder and Manage goals, drawn off-screen at a phone's width
 * and a desktop's so they can be LOOKED at (build/icon-preview/goal-*.png),
 * and the builder's drag and drop driven with real pointer events, by mouse
 * and by touch. Made-up metrics only: nothing here reads a record.
 */
class GoalBuilderPreviewTest {

    private val now = System.currentTimeMillis()
    private val stepsCfg = """{"accumulate":true,"resetMode":"fixed","periodResetAnchor":"04:00"}"""
    private val steps = PanelMetric(id = 1, name = "Steps", inputType = PanelInputType.NUMERIC, config = stepsCfg, unit = "steps")
    private val stepEntries = listOf(3200.0, 2100.0, 1500.0).mapIndexed { i, v ->
        PanelEntry(id = 100L + i, metricId = 1, timestamp = now - (i + 1) * 20 * 60_000L, valueNumeric = v)
    }
    private val owner = goalOwnerOf(steps)

    private val a = GoalExpr.NumSum(8000.0, GoalPeriod.Reset)
    private val b = GoalExpr.NumCount(3, GoalPeriod.Rolling(24.0), NumericValueFilter.Over(500.0))
    private val c = GoalExpr.NumAverage(2000.0, "over", GoalPeriod.Fixed("MON 04:00"))
    private val d = GoalExpr.NumSubPeriodFrequency(
        5, SubPeriodUnit.Day, period = GoalPeriod.Rolling(168.0), excludeFilter = ExcludeFilter(listOf(0, 6)),
        subGoal = GoalExpr.NumSum(6000.0, GoalPeriod.SubPeriod),
    )
    private val rich = GoalExpr.And(listOf(a, GoalExpr.Or(listOf(b, c)), d))

    private val meditate = PanelMetric(10, "Meditate", PanelInputType.BOOLEAN, config = """{"goalValue":true,"resetMode":"fixed","periodResetAnchor":"04:00","entryBehavior":"until-changed"}""")
    private val water = PanelMetric(11, "Water", PanelInputType.NUMERIC, config = """{"accumulate":true,"goalValue":1500,"resetMode":"fixed","periodResetAnchor":"04:00"}""", unit = "ml")
    private val mood = PanelMetric(12, "Mood", PanelInputType.MULTIPLE_CHOICE, config = """{"options":["good","flat","low"],"satisfactionCount":1,"resetMode":"fixed","periodResetAnchor":"04:00"}""")
    private val morning = PanelWithContent(
        PanelBox(7, 0, 0, 2, 1, displayConfig = """{"panelName":"Morning"}"""), listOf(meditate, water, mood),
        metricPositions = mapOf(10L to 0, 11L to 1, 12L to 2),
    )
    private val tileGoal = GoalExpr.And(listOf(
        GoalExpr.ConstituentSat(10),
        GoalExpr.Or(listOf(
            GoalExpr.RawCheck(11, GoalExpr.NumSum(1000.0, GoalPeriod.Fixed("04:00"))),
            GoalExpr.RawCheck(12, GoalExpr.StrLatestIs(listOf("good"), GoalPeriod.Fixed("04:00"))),
        )),
    ))

    @Composable
    private fun Framed(dialect: PointerDialect = PointerDialect.Touch, content: @Composable () -> Unit) {
        com.eumeter.look.EuFamily(dark = true) {
            CompositionLocalProvider(LocalPointerDialect provides dialect) {
                Surface(color = Color(0xFF14110E), modifier = Modifier.fillMaxSize()) { content() }
            }
        }
    }

    private fun shot(name: String, w: Int, h: Int, dialect: PointerDialect = PointerDialect.Touch, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f)) { Framed(dialect, content) }
        try {
            scene.render(0).close(); scene.render(400_000_000L).close()
            save(scene, name, 800_000_000L)
        } finally { scene.close() }
    }

    private fun save(scene: ImageComposeScene, name: String, nanos: Long) {
        val dir = File("build/icon-preview").apply { mkdirs() }
        File(dir, name).writeBytes(scene.render(nanos).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
    }

    @Test fun pictures() {
        val judge = { e: GoalExpr -> GoalNow.ofMetric(steps, stepEntries, e, now) }
        shot("goal-builder-phone.png", 360, 1500) { GoalBuilder(rich, {}, owner, result = judge) }
        shot("goal-builder-phone-start.png", 360, 760) { GoalBuilder(GoalAtoms.starter(owner), {}, owner, result = judge) }
        shot("goal-builder-phone-empty.png", 360, 640) { GoalBuilder(null, {}, owner) }
        shot("goal-builder-desktop.png", 1040, 760, PointerDialect.Mouse) { GoalBuilder(rich, {}, owner, result = judge) }

        val tileOwner = goalOwnerOf(morning)
        val tileEntries = listOf(
            PanelEntry(1, 10, now - 60_000, valueBool = true),
            PanelEntry(2, 11, now - 60_000, valueNumeric = 600.0),
            PanelEntry(3, 12, now - 60_000, valueText = "good"),
        )
        val judgeTile = { e: GoalExpr -> GoalNow.ofTile(morning, tileEntries, e, now) }
        shot("goal-builder-tile-phone.png", 360, 1200) { GoalBuilder(tileGoal, {}, tileOwner, result = judgeTile) }
        shot("goal-builder-tile-desktop.png", 1040, 700, PointerDialect.Mouse) { GoalBuilder(tileGoal, {}, tileOwner, result = judgeTile) }

        // The row in a metric's settings: with a built goal, and without one.
        shot("goal-field.png", 360, 300) {
            Column(Modifier.padding(16.dp)) {
                GoalField(rich.toJson().toString(), {}, owner, result = judge)
                GoalField(null, {}, owner)
            }
        }

        // Manage goals.
        fun single(id: Long, m: PanelMetric) = PanelWithContent(PanelBox(id, 0, 0), listOf(m), metricPositions = mapOf(m.id to 0))
        val built = steps.copy(config = withStoredGoal(stepsCfg, rich))
        val sleep = PanelMetric(2, "Sleep", PanelInputType.DURATION, config = """{"accumulate":true,"goalValue":27000,"resetMode":"fixed","periodResetAnchor":"04:00"}""")
        val read = PanelMetric(3, "Read", PanelInputType.BOOLEAN, config = """{"goalFrequencyCount":5,"resetMode":"fixed","periodResetAnchor":"04:00","goalPeriodMode":"rolling","goalPeriodHours":168}""")
        val lift = PanelMetric(4, "Bench press", PanelInputType.NUMERIC, config = """{"goalType":"record-high","resetMode":"none"}""", unit = "kg")
        val tileBuilt = morning.copy(panel = morning.panel.copy(displayConfig = withStoredGoal("""{"panelName":"Evening"}""", tileGoal, com.eumeter.ui.goal.PANEL_GOAL_KEY), id = 8))
        val entries = stepEntries + tileEntries + listOf(PanelEntry(9, 2, now - 3_600_000, valueNumeric = 25_200.0), PanelEntry(10, 3, now - 60_000, valueBool = true))
        val tiles = enrichPanels(listOf(single(20, built), morning, single(21, sleep), tileBuilt, single(22, read), single(23, lift)), entries, now)
        val rows = goalRows(tiles.zip(listOf("Home · page 1", "Home · page 1", "Home · page 2", "Home · page 2", "Health", "No tile")))
        shot("goal-manage-phone.png", 360, 720) { Box(Modifier.padding(12.dp)) { ManageGoalsList(rows, {}, {}) } }
        shot("goal-manage-desktop.png", 900, 620, PointerDialect.Mouse) { Box(Modifier.padding(20.dp)) { ManageGoalsList(rows, {}, {}) } }
        assertTrue(rows.size >= 8)
    }

    // ── Drag and drop, with a pointer ───────────────────────────────────────

    private class Stage(val scene: ImageComposeScene, val drag: GoalDragState, val goal: () -> GoalExpr?) {
        private val t0 = System.currentTimeMillis()
        var nowMs = 0L
        fun frames(ms: Long = 40) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                nowMs = System.currentTimeMillis() - t0
                scene.render(nowMs * 1_000_000L).close()
                Thread.sleep(4)
            }
        }

        /** Presses on the grip for [key], carries it to [to] in small steps, and (with [release]) lets go. */
        fun carry(key: Any?, to: Offset, type: PointerType, release: Boolean = true) {
            val from = assertNotNull("a grip for $key", drag.gripCentre(key)).let { drag.gripCentre(key)!! }
            // The scene reads "is it down" from the buttons for a finger too.
            val held = PointerButtons(isPrimaryPressed = true)
            val button = if (type == PointerType.Mouse) PointerButton.Primary else null
            if (type == PointerType.Mouse) { scene.sendPointerEvent(PointerEventType.Move, from, timeMillis = nowMs, type = type); frames(20) }
            scene.sendPointerEvent(PointerEventType.Press, from, timeMillis = nowMs, type = type, buttons = held, button = button)
            frames(30)
            val steps = 14
            for (i in 1..steps) {
                val at = Offset(from.x + (to.x - from.x) * i / steps, from.y + (to.y - from.y) * i / steps)
                scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = nowMs, type = type, buttons = held)
                frames(16)
            }
            if (release) {
                scene.sendPointerEvent(PointerEventType.Release, to, timeMillis = nowMs, type = type, buttons = PointerButtons(), button = button)
                frames(60)
            }
        }

        fun box(path: GoalPath) = drag.boxes().first { it.path == path }
    }

    private fun stage(w: Int, h: Int, dialect: PointerDialect, start: GoalExpr?, who: GoalOwner = owner, act: Stage.() -> Unit) {
        var goal by mutableStateOf(start)
        val drag = GoalDragState()
        val scene = ImageComposeScene(width = w, height = h, density = Density(1f)) {
            Framed(dialect) { GoalBuilder(goal, { goal = it }, who, drag = drag) }
        }
        try {
            val s = Stage(scene, drag) { goal }
            s.frames(120)
            s.act()
        } finally { scene.close() }
    }

    private val x = GoalExpr.NumSum(1.0, GoalPeriod.Reset)
    private val y = GoalExpr.NumCount(2, GoalPeriod.Reset)
    private val z = GoalExpr.NumLatest(3.0, "over", GoalPeriod.Reset)
    private val v = GoalExpr.NumAverage(4.0, "over", GoalPeriod.Reset)
    private val plain = GoalExpr.And(listOf(x, GoalExpr.Or(listOf(y, z)), v))

    private fun dragCases(w: Int, h: Int, dialect: PointerDialect, type: PointerType, tag: String) {
        // Reorder within its group: the last card carried to the top edge of the first.
        stage(w, h, dialect, plain) {
            val first = box(listOf(0))
            carry(listOf(2), Offset(first.left + 120f, first.top + 4f), type)
            assertEquals(GoalExpr.And(listOf(v, x, GoalExpr.Or(listOf(y, z)))), goal())
        }
        // Into another group: the first card carried between the inner group's two.
        stage(w, h, dialect, plain) {
            val second = box(listOf(1, 1))
            carry(listOf(0), Offset(second.left + 120f, second.top + 4f), type, release = false)
            assertEquals(GoalDrop.Into(listOf(1), 1), drag.drop)
            save(scene, "goal-drag-$tag.png", nowMs * 1_000_000L)
            scene.sendPointerEvent(PointerEventType.Release, Offset(second.left + 120f, second.top + 4f), timeMillis = nowMs, type = type, buttons = PointerButtons())
            frames(60)
            assertEquals(GoalExpr.And(listOf(GoalExpr.Or(listOf(y, x, z)), v)), goal())
        }
        // Out to the top level: an inner card carried clear of every card.
        stage(w, h, dialect, plain) {
            val root = box(emptyList())
            carry(listOf(1, 0), Offset(root.left + 120f, root.bottom + 30f), type)
            assertEquals(GoalExpr.And(listOf(x, GoalExpr.Or(listOf(z)), v, y)), goal())
        }
        // Onto another card: the builder asks "all of or any of" and changes nothing until it is answered.
        stage(w, h, dialect, plain) {
            val first = box(listOf(0))
            carry(listOf(2), Offset(first.left + 120f, (first.top + first.bottom) / 2f), type, release = false)
            assertEquals(GoalDrop.Onto(listOf(0)), drag.drop)
            scene.sendPointerEvent(PointerEventType.Release, Offset(first.left + 120f, (first.top + first.bottom) / 2f), timeMillis = nowMs, type = type, buttons = PointerButtons())
            frames(120)
            assertEquals(plain, goal())
            save(scene, "goal-drag-onto-$tag.png", nowMs * 1_000_000L)
        }
        // From the shelf into the tree: "Average" carried to the top of the first card.
        stage(w, h, dialect, GoalExpr.And(listOf(x, y))) {
            val first = box(listOf(0))
            carry("NUM_AVERAGE:", Offset(first.left + 120f, first.top + 4f), type)
            assertEquals(GoalExpr.And(listOf(GoalAtoms.make(com.eumeter.ui.goal.GoalAtomKind.NUM_AVERAGE, owner), x, y)), goal())
        }
    }

    @Test fun `cards are carried with the mouse on a desktop's width`() = dragCases(1040, 760, PointerDialect.Mouse, PointerType.Mouse, "desktop")

    @Test fun `cards are carried with a finger on a phone's width`() = dragCases(360, 1400, PointerDialect.Touch, PointerType.Touch, "phone")

    @Test fun `a tile's metric is carried from the shelf into its goal`() {
        val tileOwner = goalOwnerOf(morning)
        stage(1040, 760, PointerDialect.Mouse, GoalExpr.And(listOf(GoalExpr.ConstituentSat(10), GoalExpr.ConstituentSat(11))), tileOwner) {
            val last = box(listOf(1))
            carry("MEMBER_GOAL:12", Offset(last.left + 120f, last.bottom - 4f), PointerType.Mouse)
            assertEquals(GoalExpr.And(listOf(GoalExpr.ConstituentSat(10), GoalExpr.ConstituentSat(11), GoalExpr.ConstituentSat(12))), goal())
        }
    }
}
