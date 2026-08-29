package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.metricFormOf
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Defining a metric on the desktop.
 *
 * The rows written here have to be indistinguishable from the phone's, since
 * both write into the same `metrics` table and the merge settles them by uid.
 * The config itself comes from the shared codec, so what these pin is the
 * ROW: its shape, its lifecycle log, and that an edit changes the metric
 * rather than creating a second one.
 */
class MetricAuthoringTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-metric-authoring").toFile()
        store = DesktopStore(folder, writerId = "desk-1", deviceName = "desk")
        store.load()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun lifecycleOf(row: JSONObject): List<String> {
        val arr = runCatching { JSONArray(row.optString("lifecycleLog")) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).map { arr.optJSONObject(it)?.optString("event").orEmpty() }
    }

    // ── Creating ────────────────────────────────────────────────────────────

    @Test fun `a created metric carries its form's identity and config`() {
        val form = MetricForm(
            name = "Sleep", inputType = PanelInputType.NUMERIC, allowDecimals = true,
            unit = "h", completeColorHex = "#8FD46A", description = "hours slept",
            tags = "night", numericGoalType = "threshold", goalValue = "8",
        )
        val row = Ops.saveMetricForm(store, form)

        assertEquals("Sleep", row.optString("name"))
        assertEquals("NUMERIC", row.optString("inputType"))
        assertEquals("h", row.optString("unit"))
        assertEquals("#8FD46A", row.optString("completeColorHex"))
        assertEquals("night", row.optString("tags"))
        assertFalse(row.optBoolean("isArchived"))
        assertEquals(8.0, JSONObject(row.optString("config")).getDouble("goalValue"), 0.001)
    }

    @Test fun `creation is recorded in the metric's lifecycle`() {
        val row = Ops.saveMetricForm(store, MetricForm(name = "m", inputType = PanelInputType.BOOLEAN))
        assertEquals(listOf("CREATED"), lifecycleOf(row))
    }

    @Test fun `a whole-numbers-only metric is STORED as INTEGER`() {
        val row = Ops.saveMetricForm(
            store,
            MetricForm(name = "Reps", inputType = PanelInputType.NUMERIC, allowDecimals = false),
        )
        assertEquals("INTEGER", row.optString("inputType"))
    }

    @Test fun `optional identity fields are absent rather than blank`() {
        val row = Ops.saveMetricForm(store, MetricForm(name = "m", inputType = PanelInputType.BOOLEAN))
        // A blank unit written as "" would show as an empty unit on the panel.
        assertFalse(row.has("unit"))
        assertFalse(row.has("icon"))
        assertFalse(row.has("description"))
        assertFalse(row.has("completeColorHex"))
    }

    // ── Editing ─────────────────────────────────────────────────────────────

    @Test fun `editing changes the metric rather than making a second one`() {
        val created = Ops.saveMetricForm(store, MetricForm(name = "Old", inputType = PanelInputType.BOOLEAN))
        val uid = created.optString("uid")

        Ops.saveMetricForm(
            store,
            MetricForm(name = "New", inputType = PanelInputType.BOOLEAN),
            existing = created,
        )

        val live = store.rows("metrics").filter { !it.has("deletedAt") }
        assertEquals("one metric, edited", 1, live.size)
        assertEquals(uid, live.single().optString("uid"))
        assertEquals("New", live.single().optString("name"))
    }

    @Test fun `clearing an optional field removes it`() {
        val created = Ops.saveMetricForm(
            store,
            MetricForm(name = "m", inputType = PanelInputType.NUMERIC, allowDecimals = true, unit = "kg"),
        )
        val edited = Ops.saveMetricForm(
            store,
            MetricForm(name = "m", inputType = PanelInputType.NUMERIC, allowDecimals = true, unit = ""),
            existing = created,
        )
        assertFalse("an emptied unit is gone, not blank", edited.has("unit"))
    }

    @Test fun `retyping is written into the lifecycle, with both types`() {
        val created = Ops.saveMetricForm(store, MetricForm(name = "m", inputType = PanelInputType.BOOLEAN))
        val retyped = Ops.saveMetricForm(
            store,
            MetricForm(name = "m", inputType = PanelInputType.STRING),
            existing = created,
        )
        assertEquals(listOf("CREATED", "RETYPED"), lifecycleOf(retyped))
        val arr = JSONArray(retyped.optString("lifecycleLog"))
        val event = arr.getJSONObject(arr.length() - 1)
        assertEquals("BOOLEAN", event.optString("from"))
        assertEquals("STRING", event.optString("to"))
    }

    @Test fun `an edit that keeps the type logs nothing new`() {
        val created = Ops.saveMetricForm(store, MetricForm(name = "m", inputType = PanelInputType.BOOLEAN))
        val edited = Ops.saveMetricForm(
            store,
            MetricForm(name = "renamed", inputType = PanelInputType.BOOLEAN),
            existing = created,
        )
        assertEquals(listOf("CREATED"), lifecycleOf(edited))
    }

    // ── Archiving ───────────────────────────────────────────────────────────

    @Test fun `archiving and unarchiving are both recorded`() {
        val created = Ops.saveMetricForm(store, MetricForm(name = "m", inputType = PanelInputType.BOOLEAN))
        Ops.setMetricArchived(store, created, true)
        val archived = store.row("metrics", created.optString("uid"))!!
        assertTrue(archived.optBoolean("isArchived"))
        assertEquals(listOf("CREATED", "ARCHIVED"), lifecycleOf(archived))

        Ops.setMetricArchived(store, archived, false)
        val back = store.row("metrics", created.optString("uid"))!!
        assertFalse(back.optBoolean("isArchived"))
        assertEquals(listOf("CREATED", "ARCHIVED", "UNARCHIVED"), lifecycleOf(back))
    }

    // ── The round trip that matters ─────────────────────────────────────────

    @Test fun `a saved metric reopens in the editor as the same metric`() {
        val form = MetricForm(
            name = "Focus", inputType = PanelInputType.DURATION,
            numericGoalType = "threshold", goalValue = "90",
            resetMode = "fixed", fixedPeriodType = "weekly",
            fixedPeriodWeekdays = listOf("MON", "THU"), fixedPeriodTime = "05:30",
            goalPeriodMode = "rolling", goalPeriodValue = "7", goalPeriodUnit = "days",
        )
        val row = Ops.saveMetricForm(store, form)

        val reopened = metricFormOf(
            name = row.optString("name"),
            inputType = PanelInputType.valueOf(row.optString("inputType")),
            config = row.optString("config"),
            unit = row.optString("unit"),
        )
        assertEquals("threshold", reopened.numericGoalType)
        assertEquals("90", reopened.goalValue)
        assertEquals("fixed", reopened.resetMode)
        assertEquals("weekly", reopened.fixedPeriodType)
        assertEquals(listOf("MON", "THU"), reopened.fixedPeriodWeekdays)
        assertEquals("05:30", reopened.fixedPeriodTime)
        assertEquals("rolling", reopened.goalPeriodMode)
        assertEquals("7", reopened.goalPeriodValue)
        assertEquals("days", reopened.goalPeriodUnit)
    }

    @Test fun `a boolean frequency goal defined here survives to the record`() {
        // The bug that made the shared codec necessary: this was silently
        // dropped by the phone's CREATE path.
        val row = Ops.saveMetricForm(
            store,
            MetricForm(
                name = "Gym", inputType = PanelInputType.BOOLEAN,
                boolGoalType = "frequency", boolGoalFrequencyCount = "3",
            ),
        )
        assertEquals(3, JSONObject(row.optString("config")).optInt("goalFrequencyCount"))
    }

    @Test fun `a metric defined here survives a reload from the folder`() {
        Ops.saveMetricForm(
            store,
            MetricForm(name = "Kept", inputType = PanelInputType.MULTIPLE_CHOICE,
                multipleChoiceOptions = listOf("A", "B")),
        )
        store.save()

        val reopened = DesktopStore(folder, writerId = "desk-1", deviceName = "desk").also { it.load() }
        val row = reopened.rows("metrics").single { !it.has("deletedAt") }
        assertEquals("Kept", row.optString("name"))
        assertNotNull(JSONObject(row.optString("config")).optJSONArray("options"))
    }

    // ── Goal history ────────────────────────────────────────────────────────
    //
    // NOTE ON SCOPE: no editor on EITHER platform authors a `goalExpr` yet —
    // the GoalBuilder that would (docs/GOALBUILDER_SPEC.md) is unbuilt, and
    // the standard goal fields write legacy keys instead. What these pin is
    // that the desktop's write contract already matches the phone's, so the
    // history is complete from the first goal ever built rather than
    // starting at whichever device happened to author it.

    @Test
    fun `saving a metric with a goalExpr records it in the goal history`() {
        val cfgWithGoal = org.json.JSONObject()
            .put("goalExpr", org.json.JSONObject().put("kind", "threshold").put("value", 3))
            .toString()
        val metric = store.newRow("metrics") {
            put("name", "Water"); put("inputType", "NUMERIC")
            put("config", "{}"); put("isArchived", false)
            put("createdAt", 1_000L)
        }
        Ops.saveMetricForm(
            store,
            metricFormOf("Water", PanelInputType.NUMERIC, cfgWithGoal),
            existing = metric,
        )

        val history = store.rows("goalExprHistory")
        assertEquals(1, history.size)
        assertEquals(metric.optString("uid"), history[0].optString("metricUid"))
        assertTrue(history[0].optString("exprJson").contains("threshold"))
    }

    @Test
    fun `re-saving an unchanged goal does not record a second history row`() {
        val cfgWithGoal = org.json.JSONObject()
            .put("goalExpr", org.json.JSONObject().put("kind", "threshold").put("value", 3))
            .toString()
        val metric = store.newRow("metrics") {
            put("name", "Water"); put("inputType", "NUMERIC")
            put("config", cfgWithGoal); put("isArchived", false)
            put("createdAt", 1_000L)
        }
        val form = metricFormOf("Water", PanelInputType.NUMERIC, cfgWithGoal)
        Ops.saveMetricForm(store, form, existing = metric)
        Ops.saveMetricForm(store, form, existing = store.row("metrics", metric.optString("uid")))

        assertEquals(
            "history records CHANGES; an unchanged goal is not one",
            0, store.rows("goalExprHistory").size,
        )
    }

    @Test
    fun `a metric with no goal writes no history`() {
        Ops.saveMetricForm(store, metricFormOf("Water", PanelInputType.NUMERIC, "{}"))
        assertEquals(0, store.rows("goalExprHistory").size)
    }

}
