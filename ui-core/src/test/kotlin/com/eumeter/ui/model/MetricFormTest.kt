package com.eumeter.ui.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The metric editor's substance: form → config JSON → form.
 *
 * A metric's behaviour lives in its config, so a key written under the wrong
 * name, or dropped, is a metric that silently behaves differently from the one
 * the user described. This codec used to exist twice in :app and the copies had
 * drifted — the create path never wrote the boolean "frequency" goal at all.
 * These pin every branch, and the round trip is the strongest statement: what
 * you set is what you get back.
 */
class MetricFormTest {

    private fun cfg(form: MetricForm) = JSONObject(form.toConfigJson())

    /** form → JSON → form, as the editor does when you save and reopen. */
    private fun roundTrip(form: MetricForm): MetricForm = metricFormOf(
        name = form.name,
        inputType = form.storedInputType,
        config = form.toConfigJson(),
        unit = form.unit,
        tags = form.tags,
    )

    // ── The drift bug this file exists for ──────────────────────────────────

    @Test fun `a boolean frequency goal is written, not silently dropped`() {
        val form = MetricForm(
            name = "Gym", inputType = PanelInputType.BOOLEAN,
            boolGoalType = "frequency",
            boolGoalFrequencyCount = "3",
            boolGoalFrequencyTarget = "true",
        )
        val c = cfg(form)
        assertEquals(3, c.optInt("goalFrequencyCount"))
        // true is the default, so it is deliberately NOT persisted.
        assertFalse("saving the default is noise", c.has("goalFrequencyTarget"))
    }

    @Test fun `a frequency goal targeting false persists the target`() {
        val form = MetricForm(
            name = "Skipped", inputType = PanelInputType.BOOLEAN,
            boolGoalType = "frequency",
            boolGoalFrequencyCount = "2",
            boolGoalFrequencyTarget = "false",
        )
        assertFalse(cfg(form).getBoolean("goalFrequencyTarget"))
    }

    @Test fun `a frequency goal survives the round trip`() {
        val form = MetricForm(
            name = "Gym", inputType = PanelInputType.BOOLEAN,
            boolGoalType = "frequency", boolGoalFrequencyCount = "3",
        )
        val back = roundTrip(form)
        assertEquals("frequency", back.boolGoalType)
        assertEquals("3", back.boolGoalFrequencyCount)
    }

    // ── Boolean goals ───────────────────────────────────────────────────────

    @Test fun `a boolean target goal round-trips both ways round`() {
        listOf("true", "false").forEach { want ->
            val form = MetricForm(
                name = "b", inputType = PanelInputType.BOOLEAN,
                boolGoalType = "target", boolGoalValue = want,
            )
            val back = roundTrip(form)
            assertEquals("target", back.boolGoalType)
            assertEquals(want, back.boolGoalValue)
        }
    }

    @Test fun `a boolean count goal round-trips`() {
        val back = roundTrip(
            MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
                boolGoalType = "count", boolGoalCount = "5"),
        )
        assertEquals("count", back.boolGoalType)
        assertEquals("5", back.boolGoalCount)
    }

    @Test fun `no boolean goal stays no goal`() {
        assertEquals("", roundTrip(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN)).boolGoalType)
    }

    // ── Numeric ─────────────────────────────────────────────────────────────

    @Test fun `numeric slider bounds and scale round-trip`() {
        val form = MetricForm(
            name = "Weight", inputType = PanelInputType.NUMERIC, allowDecimals = true,
            entryMethod = "slider", sliderMin = "40", sliderMax = "120", sliderScale = "log",
        )
        val back = roundTrip(form)
        assertEquals("slider", back.entryMethod)
        assertEquals("40", back.sliderMin)
        assertEquals("120", back.sliderMax)
        assertEquals("log", back.sliderScale)
    }

    @Test fun `whole-numbers-only numerics store as INTEGER but show as NUMERIC`() {
        val form = MetricForm(name = "Reps", inputType = PanelInputType.NUMERIC, allowDecimals = false)
        assertEquals(PanelInputType.INTEGER, form.storedInputType)
        // Reopening shows it as a numeric with decimals off, not as a
        // separate kind of metric.
        val back = roundTrip(form)
        assertEquals(PanelInputType.NUMERIC, back.inputType)
        assertFalse(back.allowDecimals)
    }

    @Test fun `a numeric threshold goal round-trips with its direction`() {
        val back = roundTrip(
            MetricForm(name = "n", inputType = PanelInputType.NUMERIC, allowDecimals = true,
                numericGoalType = "threshold", goalValue = "8",
                goalDirection = "under", numericGoalSubtype = "total"),
        )
        assertEquals("threshold", back.numericGoalType)
        assertEquals("8", back.goalValue)
        assertEquals("under", back.goalDirection)
        assertEquals("total", back.numericGoalSubtype)
    }

    @Test fun `a record goal keeps its high-low direction`() {
        listOf("high", "low").forEach { dir ->
            val back = roundTrip(
                MetricForm(name = "n", inputType = PanelInputType.NUMERIC, allowDecimals = true,
                    numericGoalType = "record", numericGoalSubtype = dir),
            )
            assertEquals("record", back.numericGoalType)
            assertEquals(dir, back.numericGoalSubtype)
        }
    }

    @Test fun `entryBehavior is written verbatim, never rewritten`() {
        // The writer used to force "timestamped" whenever accumulate was on,
        // while the reader trusted the stored value — an explicit choice
        // survived the read, showed in the editor, and was silently flipped
        // on save. What the user set is what is written; event-vs-state
        // semantics read `accumulate` itself, not this field.
        val c = cfg(MetricForm(name = "n", inputType = PanelInputType.NUMERIC,
            accumulate = true, entryBehavior = "until-changed"))
        assertEquals("the user's setting round-trips untouched",
            "until-changed", c.optString("entryBehavior"))
    }

    // ── Duration: the minutes/seconds domain change ─────────────────────────

    @Test fun `a duration threshold is entered in minutes and stored in seconds`() {
        val c = cfg(MetricForm(name = "Focus", inputType = PanelInputType.DURATION,
            numericGoalType = "threshold", goalValue = "90"))
        assertEquals(5400.0, c.getDouble("goalValue"), 0.001)
    }

    @Test fun `a duration threshold comes back in minutes`() {
        val back = roundTrip(MetricForm(name = "Focus", inputType = PanelInputType.DURATION,
            numericGoalType = "threshold", goalValue = "90"))
        assertEquals("90", back.goalValue)
    }

    // ── Periods ─────────────────────────────────────────────────────────────

    @Test fun `a daily fixed period writes just its time`() {
        val c = cfg(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            resetMode = "fixed", fixedPeriodType = "daily", fixedPeriodTime = "06:30"))
        assertEquals("06:30", c.optString("periodResetAnchor"))
    }

    @Test fun `a weekly period lists its days before the time`() {
        val c = cfg(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            resetMode = "fixed", fixedPeriodType = "weekly",
            fixedPeriodWeekdays = listOf("WED", "MON"), fixedPeriodTime = "05:00"))
        // Sorted, so the same choice always writes the same anchor.
        assertEquals("MON,WED 05:00", c.optString("periodResetAnchor"))
    }

    @Test fun `a monthly period lists its days of month`() {
        val c = cfg(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            resetMode = "fixed", fixedPeriodType = "monthly",
            fixedPeriodDaysOfMonth = listOf(15, 1), fixedPeriodTime = "07:00"))
        assertEquals("1,15 07:00", c.optString("periodResetAnchor"))
    }

    @Test fun `weekly and monthly anchors round-trip`() {
        val weekly = roundTrip(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            resetMode = "fixed", fixedPeriodType = "weekly",
            fixedPeriodWeekdays = listOf("MON", "FRI"), fixedPeriodTime = "05:00"))
        assertEquals("weekly", weekly.fixedPeriodType)
        assertEquals(listOf("FRI", "MON"), weekly.fixedPeriodWeekdays)
        assertEquals("05:00", weekly.fixedPeriodTime)

        val monthly = roundTrip(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            resetMode = "fixed", fixedPeriodType = "monthly",
            fixedPeriodDaysOfMonth = listOf(1, 15), fixedPeriodTime = "07:00"))
        assertEquals("monthly", monthly.fixedPeriodType)
        assertEquals(listOf(1, 15), monthly.fixedPeriodDaysOfMonth)
    }

    @Test fun `period units survive as the unit they were entered in`() {
        val days = roundTrip(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            resetMode = "rolling", periodValue = "3", periodUnit = "days"))
        assertEquals("3", days.periodValue)
        assertEquals("days", days.periodUnit)

        val mins = roundTrip(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            resetMode = "rolling", periodValue = "30", periodUnit = "minutes"))
        assertEquals("30", mins.periodValue)
        assertEquals("minutes", mins.periodUnit)
    }

    @Test fun `a non-resetting metric writes no period anchor`() {
        val c = cfg(MetricForm(name = "s", inputType = PanelInputType.STRING, resetMode = "none"))
        assertFalse(c.has("periodResetAnchor"))
    }

    // ── Goal period, separate from the reset period ─────────────────────────

    @Test fun `a goal period tied to the reset period writes nothing`() {
        val c = cfg(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN, goalPeriodMode = "same"))
        assertFalse(c.has("goalPeriodMode"))
        assertFalse(c.has("goalPeriodHours"))
    }

    @Test fun `a rolling goal period round-trips`() {
        val back = roundTrip(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            goalPeriodMode = "rolling", goalPeriodValue = "7", goalPeriodUnit = "days"))
        assertEquals("rolling", back.goalPeriodMode)
        assertEquals("7", back.goalPeriodValue)
        assertEquals("days", back.goalPeriodUnit)
    }

    @Test fun `a fixed goal period round-trips its anchor`() {
        val back = roundTrip(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN,
            goalPeriodMode = "fixed", goalPeriodFixedType = "weekly",
            goalPeriodFixedWeekdays = listOf("SUN"), goalPeriodFixedTime = "09:00"))
        assertEquals("fixed", back.goalPeriodMode)
        assertEquals("weekly", back.goalPeriodFixedType)
        assertEquals(listOf("SUN"), back.goalPeriodFixedWeekdays)
        assertEquals("09:00", back.goalPeriodFixedTime)
    }

    // ── Choice / text ───────────────────────────────────────────────────────

    @Test fun `multiple choice options round-trip in order`() {
        val back = roundTrip(MetricForm(name = "mc", inputType = PanelInputType.MULTIPLE_CHOICE,
            multipleChoiceOptions = listOf("Low", "Mid", "High"), allowFreeEntry = true))
        assertEquals(listOf("Low", "Mid", "High"), back.multipleChoiceOptions)
        assertTrue(back.allowFreeEntry)
    }

    @Test fun `a satisfaction count round-trips`() {
        val back = roundTrip(MetricForm(name = "s", inputType = PanelInputType.STRING,
            satisfactionCount = "3"))
        assertEquals("3", back.satisfactionCount)
    }

    // ── Note / to-do ────────────────────────────────────────────────────────

    @Test fun `note colour modes round-trip, with length keeping its threshold`() {
        val back = roundTrip(MetricForm(name = "n", inputType = PanelInputType.NOTE,
            noteColourMode = "length", noteLengthFull = "800"))
        assertEquals("length", back.noteColourMode)
        assertEquals("800", back.noteLengthFull)
    }

    @Test fun `a todo cleanup cadence round-trips, and the default is unwritten`() {
        assertFalse(cfg(MetricForm(name = "t", inputType = PanelInputType.TODO,
            todoCleanup = "reset")).has("todoCleanup"))
        assertEquals("weekly", roundTrip(MetricForm(name = "t", inputType = PanelInputType.TODO,
            todoCleanup = "weekly")).todoCleanup)
    }

    // ── Alarms ──────────────────────────────────────────────────────────────

    @Test fun `snooze choices round-trip and reject junk`() {
        val back = roundTrip(MetricForm(name = "a", inputType = PanelInputType.ALARM,
            alarmSnooze = "5, 10, x, -3, 20"))
        assertEquals("only positive whole minutes are snoozes", "5,10,20", back.alarmSnooze)
    }

    @Test fun `an armed alarm writes nothing, a disarmed one says so`() {
        assertFalse(cfg(MetricForm(name = "a", inputType = PanelInputType.ALARM,
            alarmsOn = true)).has("alarmsOn"))
        assertFalse(cfg(MetricForm(name = "a", inputType = PanelInputType.ALARM,
            alarmsOn = false)).getBoolean("alarmsOn"))
    }

    // ── Cross-cutting ───────────────────────────────────────────────────────

    @Test fun `a display name round-trips and is trimmed`() {
        val back = roundTrip(MetricForm(name = "raw", inputType = PanelInputType.BOOLEAN,
            displayName = "  Shown  "))
        assertEquals("Shown", back.displayName)
    }

    @Test fun `defaults write nothing, so a plain metric has a small config`() {
        val c = cfg(MetricForm(name = "b", inputType = PanelInputType.BOOLEAN))
        assertFalse(c.has("displayName"))
        assertFalse(c.has("showValue"))
        assertFalse(c.has("exportAsFile"))
        assertFalse(c.has("resetValue"))
    }

    @Test fun `a reset value round-trips even while the metric does not reset`() {
        // Written whenever set (only READ when the metric resets): the old
        // conditional write meant "switch reset to never, save, switch
        // back" silently ate the configured value.
        assertEquals("kept through a never-resetting save",
            "0", cfg(MetricForm(name = "s", inputType = PanelInputType.STRING,
                resetMode = "none", resetValue = "0")).optString("resetValue"))
        assertEquals("0", cfg(MetricForm(name = "n", inputType = PanelInputType.NUMERIC,
            allowDecimals = true, resetMode = "fixed", resetValue = "0")).optString("resetValue"))
    }

    @Test fun `spacer and room metrics carry no behaviour config`() {
        listOf(PanelInputType.SPACER, PanelInputType.ROOM).forEach { type ->
            val c = cfg(MetricForm(name = "x", inputType = type))
            assertFalse("$type should not write reset machinery", c.has("resetMode"))
        }
    }

    @Test fun `a malformed config still opens rather than refusing to`() {
        val back = metricFormOf(name = "m", inputType = PanelInputType.BOOLEAN, config = "not json")
        assertEquals("m", back.name)
        assertEquals(PanelInputType.BOOLEAN, back.inputType)
    }

    @Test fun `unknown keys from a newer build are ignored, not fatal`() {
        val back = metricFormOf(name = "m", inputType = PanelInputType.BOOLEAN,
            config = """{"resetMode":"fixed","somethingNewer":42}""")
        assertEquals("fixed", back.resetMode)
    }

    @Test fun `identity fields cross the codec untouched`() {
        val back = metricFormOf(
            name = "Sleep", inputType = PanelInputType.NUMERIC, config = "{}",
            unit = "h", icon = "moon", completeColorHex = "#8FD46A",
            incompleteColorHex = "#D4555B", description = "hours",
            groupTag = "health", tags = "night", surveyId = 4,
        )
        assertEquals("h", back.unit)
        assertEquals("moon", back.icon)
        assertEquals("#8FD46A", back.completeColorHex)
        assertEquals("#D4555B", back.incompleteColorHex)
        assertEquals("hours", back.description)
        assertEquals("health", back.groupTag)
        assertEquals("night", back.tags)
        assertEquals(4L, back.surveyId)
    }

    // ── Unknown config keys survive an edit ─────────────────────────────────
    //
    // toConfigJson() rebuilds the config from the form's own fields, so any
    // key the form has no field for used to be DELETED by the act of saving.
    // goalExpr is the live case: the evaluator already honours one
    // (PanelValueEngine), but no editor authors one yet, so the first goal
    // ever built would have been erased by the next visit to the editor.

    @Test
    fun `a goalExpr survives a round trip through the editor`() {
        val config = JSONObject()
            .put("accumulate", true)
            .put("goalExpr", JSONObject().put("kind", "all").put("of", JSONArray()))
            .toString()

        val saved = JSONObject(
            metricFormOf("Water", PanelInputType.NUMERIC, config).toConfigJson(),
        )

        assertTrue("the editor must not delete a goal it cannot show", saved.has("goalExpr"))
        assertEquals("all", saved.getJSONObject("goalExpr").getString("kind"))
    }

    // ── The built goal (ui/goal GoalBuilder) has a field of its own ─────────

    private val builtGoal = GoalExpr.And(listOf(
        GoalExpr.NumSum(8000.0, GoalPeriod.Reset),
        GoalExpr.NumCount(3, GoalPeriod.Rolling(168.0), NumericValueFilter.Over(100.0)),
    ))

    @Test
    fun `a built goal is read into its field and written back the same`() {
        val config = JSONObject().put("accumulate", true).put("goalExpr", builtGoal.toJson()).toString()
        val form = metricFormOf("Steps", PanelInputType.NUMERIC, config)

        assertEquals(builtGoal, GoalExpr.fromJsonString(form.goalExprJson!!))
        assertFalse("its own field now: a carried copy would shadow an edit", form.unknownConfigKeys.containsKey("goalExpr"))
        assertEquals(builtGoal, GoalExpr.fromJson(cfg(form).getJSONObject("goalExpr")))
    }

    @Test
    fun `a goal built in the editor is written, and changing it replaces the stored one`() {
        val first = MetricForm(name = "Steps", inputType = PanelInputType.NUMERIC, goalExprJson = builtGoal.toJson().toString())
        val reopened = roundTrip(first)
        val changed = GoalExpr.NumAverage(7.0, "over", GoalPeriod.Fixed("MON 04:00"))

        val saved = cfg(reopened.copy(goalExprJson = changed.toJson().toString()))

        assertEquals(changed, GoalExpr.fromJson(saved.getJSONObject("goalExpr")))
    }

    @Test
    fun `use a simple goal instead takes the built goal out and gives the simple one back`() {
        val form = MetricForm(
            name = "Steps", inputType = PanelInputType.NUMERIC,
            numericGoalType = "threshold", goalValue = "10000", goalDirection = "over",
            goalExprJson = builtGoal.toJson().toString(),
        )
        // While a goal is built the simple goal's keys are still written: the
        // engine ignores them, and they are what comes back when it is cleared.
        val both = cfg(form)
        assertTrue(both.has("goalExpr"))
        assertEquals(10000.0, both.getDouble("goalValue"), 0.0)

        val cleared = cfg(roundTrip(form).copy(goalExprJson = null))
        assertFalse("clearing must not leave the goal behind as a carried key", cleared.has("goalExpr"))
        assertEquals(10000.0, cleared.getDouble("goalValue"), 0.0)
    }

    @Test
    fun `something else stored under goalExpr is not read as a goal and still rides through`() {
        val config = JSONObject().put("goalExpr", "not an object").toString()
        val form = metricFormOf("Water", PanelInputType.NUMERIC, config)

        assertEquals(null, form.goalExprJson)
        assertEquals("not an object", cfg(form).getString("goalExpr"))
    }

    @Test
    fun `an unknown key from a newer build survives a round trip`() {
        val config = JSONObject().put("somethingFromTheFuture", 42).toString()
        val saved = JSONObject(
            metricFormOf("Water", PanelInputType.NUMERIC, config).toConfigJson(),
        )
        assertEquals(42, saved.getInt("somethingFromTheFuture"))
    }

    @Test
    fun `an edited key is not overwritten by its carried copy`() {
        // accumulate IS modelled, so the form's value must win — the carry
        // must never resurrect the value the user just changed away from.
        val config = JSONObject().put("accumulate", true).toString()
        val form = metricFormOf("Water", PanelInputType.NUMERIC, config)
        val saved = JSONObject(form.copy(accumulate = false).toConfigJson())

        assertFalse(saved.getBoolean("accumulate"))
    }

    @Test
    fun `a config with only known keys carries nothing extra`() {
        val config = JSONObject().put("accumulate", true).put("showValue", false).toString()
        val form = metricFormOf("Water", PanelInputType.NUMERIC, config)
        assertTrue(
            "known keys must not be carried — they would shadow later edits",
            form.unknownConfigKeys.isEmpty(),
        )
    }


    @Test
    fun `a single reminder's one field is its name, and the panel option round-trips`() {
        val form = MetricForm(
            inputType = PanelInputType.REMINDER, reminderMode = "single", reminderClearWhenPassed = true,
            reminderItems = listOf(com.eumeter.ui.util.ReminderEditItem(
                text = "", schedule = com.eumeter.ui.util.AlarmEditItem(type = "once", time = "17:00"),
            )),
        )
        val named = form.withSingleReminderNamed()
        assertEquals("Reminder 17:00", named.name)
        assertEquals("Reminder 17:00", named.reminderItems.single().text)
        val back = roundTrip(named)
        assertTrue(back.reminderClearWhenPassed)
        assertEquals("Reminder 17:00", back.reminderItems.single().text)
        assertFalse(roundTrip(MetricForm(inputType = PanelInputType.REMINDER)).reminderClearWhenPassed)
        // A set behind a door is named by the person, as before.
        assertFalse(MetricForm(inputType = PanelInputType.REMINDER, reminderMode = "manager").isSingleReminder)
    }
}
