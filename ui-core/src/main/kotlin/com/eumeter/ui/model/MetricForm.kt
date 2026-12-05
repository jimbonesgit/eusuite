package com.eumeter.ui.model

import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmsToJson
import com.eumeter.ui.util.parseAlarmEditItems
import com.eumeter.ui.util.parseReminderEditItems
import org.json.JSONArray
import org.json.JSONObject

/**
 * WHAT A METRIC IS, as a form — and the config JSON it becomes.
 *
 * A metric's behaviour lives almost entirely in its `config` JSON: goals,
 * reset periods, entry method, alarms, colour rules. Reading and
 * writing that JSON is the whole substance of the metric editor, and it is
 * pure data work — no Android in it anywhere.
 *
 * It used to live in :app, twice: CreateMetricViewModel.buildConfig and
 * MetricDetailViewModel.buildConfig were near-identical copies, and they HAD
 * DRIFTED. The create path was missing the boolean "frequency" goal branch
 * entirely, so a frequency goal chosen while creating a metric was silently
 * dropped, then worked the moment you edited the metric afterwards. The two
 * also disagreed about where `resetValue` was written. One definition, here,
 * is what stops that recurring — and it is what lets the desktop offer the
 * same editor rather than a second, weaker idea of what a metric is.
 *
 * [MetricForm] mirrors the shape the Android form already used, minus its
 * transient UI fields (isSaving, error, targetPanelId) which are a screen's
 * business rather than a metric's.
 */
data class MetricForm(
    val name: String = "",
    val inputType: PanelInputType = PanelInputType.BOOLEAN,
    /** SURVEY type: the survey this metric launches; -1 = not chosen yet. */
    val surveyId: Long = -1L,
    val unit: String = "",
    val icon: String = "",
    // Two-slot colour model (docs/design-system/COLOUR.md). completeColorHex
    // defaults to amber; incompleteColorHex is opt-in and defaults to warm grey.
    val completeColorHex: String = "",
    val incompleteColorHex: String = "",
    val description: String = "",
    val groupTag: String = "",
    val tags: String = "",
    val displayName: String = "",

    // ── Numeric ─────────────────────────────────────────────────────────────
    val tapIncrement: String = "1",
    /** Whether entries accumulate over the period. */
    val accumulate: Boolean = true,
    /** false = integer-only values (stored as INTEGER). */
    val allowDecimals: Boolean = false,
    /** "tap" | "slider" | "free" */
    val entryMethod: String = "slider",
    val sliderMin: String = "0",
    val sliderMax: String = "100",
    /** "linear" | "log" */
    val sliderScale: String = "linear",
    /** "none" | "count" | "threshold" | "record" */
    val numericGoalType: String = "none",
    /** threshold: "latest"|"total"; record: "high"|"low" */
    val numericGoalSubtype: String = "latest",
    val goalValue: String = "",
    val goalDirection: String = "over",
    val goalCheckMode: String = "latest",

    // ── Boolean ─────────────────────────────────────────────────────────────
    /** "toggle" | "split" */
    val tapMode: String = "toggle",
    /** BOOLEAN (entryBehavior=timestamped, tapMode=toggle): "true" | "false" */
    val tapMeans: String = "true",
    /** "" = none | "target" | "count" | "frequency" */
    val boolGoalType: String = "",
    val boolGoalValue: String = "",
    val boolGoalCount: String = "",
    val boolGoalFrequencyCount: String = "",
    val boolGoalFrequencyTarget: String = "true",

    // ── Text / choice / survey ──────────────────────────────────────────────
    val satisfactionCount: String = "",
    val multipleChoiceOptions: List<String> = emptyList(),
    val allowFreeEntry: Boolean = false,

    // ── Duration / alarm ────────────────────────────────────────────────────
    val alarmItems: List<AlarmEditItem> = emptyList(),
    val alarmsOn: Boolean = true,
    val alarmMessage: String = "",
    val alarmSound: String = "",
    /** Snooze choices, comma-separated minutes ("" = none). */
    val alarmSnooze: String = "10",

    // ── Timer ───────────────────────────────────────────────────────────────
    // The same two things its panel's sheet sets; its ring sound is
    // [alarmSound], the alarm's own key. Kept lengths and the link are the
    // sheet's alone and ride through as unknown keys.
    val timerMode: String = com.eumeter.ui.time.TIMER_MODE_COUNTDOWN,
    /** The countdown's length as typed: "10", "1:30", "90s". */
    val timerLength: String = com.eumeter.ui.time.formatTimerClock(com.eumeter.ui.time.TIMER_DEFAULT_SECS),

    // ── Reminders (the alarm that doesn't ring) ────────────────────────────
    val reminderItems: List<com.eumeter.ui.util.ReminderEditItem> = emptyList(),
    /** "single" (one reminder, the panel IS it) | "manager" (a set behind a door). */
    val reminderMode: String = "single",
    /** A single reminder's panel goes once it has fired and nothing is
     *  coming up — the firing stays in the record (Jim, 2026-10-01). */
    val reminderClearWhenPassed: Boolean = false,

    // ── Note / to-do ────────────────────────────────────────────────────────
    /** "auto" | "lit" | "unlit" | "length" | "checkDone" | "checkProgress" */
    val noteColourMode: String = "auto",
    val noteLengthFull: String = "500",
    /** "reset" | "daily" | "weekly" | "monthly" | "never" */
    val todoCleanup: String = "reset",

    // ── Reset period ────────────────────────────────────────────────────────
    /** "fixed" | "rolling" | "none" */
    val resetMode: String = "fixed",
    /** Power-user: value the metric resets TO; empty = type default. */
    val resetValue: String = "",
    val periodValue: String = "24",
    /** "minutes" | "hours" | "days" */
    val periodUnit: String = "hours",
    /** "daily" | "weekly" | "monthly" */
    val fixedPeriodType: String = "daily",
    val fixedPeriodTime: String = "04:00",
    val fixedPeriodWeekdays: List<String> = listOf("MON"),
    val fixedPeriodDaysOfMonth: List<Int> = listOf(1),
    /** "until-changed" | "timestamped"; only meaningful when resetMode == "none". */
    val entryBehavior: String = "until-changed",

    // ── Goal period (separate from the reset period) ────────────────────────
    /** "same" | "rolling" | "fixed" */
    val goalPeriodMode: String = "same",
    val goalPeriodValue: String = "48",
    val goalPeriodUnit: String = "hours",
    val goalPeriodFixedType: String = "daily",
    val goalPeriodFixedTime: String = "04:00",
    val goalPeriodFixedWeekdays: List<String> = listOf("MON"),
    val goalPeriodFixedDaysOfMonth: List<Int> = listOf(1),

    // ── Edit lock (metric ROW columns, not config) ──────────────────────────
    /** "GRACE_WINDOW" | "ALWAYS_EDITABLE"; note-like types are always editable. */
    val editLockMode: String = "GRACE_WINDOW",
    val editGraceMinutes: String = "5",

    // ── Panel / record behaviour ────────────────────────────────────────────
    val showValue: Boolean = true,
    /** Backup writes this metric's history as a readable exports/ file. */
    val exportAsFile: Boolean = false,
    /** How the tile shows itself (TileChannels.kt). The default is today's tile and writes nothing. */
    val tileChannels: TileChannels = TileChannels.DEFAULT,
    /**
     * The goal built in the GoalBuilder (ui/goal), as its stored JSON; null =
     * the simple goal fields above are the goal. While it is set the engine
     * follows it and not them; they are still written, so "Use a simple goal
     * instead" gives back the goal that was there. Text and not a tree, so a
     * goal a newer build wrote is carried through to the letter.
     */
    val goalExprJson: String? = null,

    /**
     * Config keys this form does not model, carried through untouched.
     *
     * [toConfigJson] builds the config from the fields above, so anything it
     * has no field for was silently DELETED the moment a metric was edited —
     * on both platforms, since this codec is shared. `goalExpr` was the live
     * example until it got a field of its own ([goalExprJson]): the evaluator
     * honoured it before anything authored one, so the first goal ever built
     * would have been erased by the next visit to the editor.
     *
     * Populated by [metricFormOf] and re-emitted by [toConfigJson]. Keys the
     * form DOES model are never in here — they'd overwrite the edit.
     */
    val unknownConfigKeys: Map<String, Any> = emptyMap(),
) {
    /**
     * The type actually STORED.
     *
     * A whole-numbers-only numeric metric is stored as INTEGER; the form shows
     * it as NUMERIC with the decimals switch off, because "integer" is a
     * storage fact rather than a kind of thing to measure.
     */
    val storedInputType: PanelInputType
        get() = if (inputType == PanelInputType.NUMERIC && !allowDecimals) {
            PanelInputType.INTEGER
        } else inputType
}

/** Hours for one period, whatever unit the form is expressed in. */
private fun hoursOf(value: String, unit: String): Double? =
    value.toDoubleOrNull()?.let { v ->
        when (unit) {
            "minutes" -> v / 60.0
            "days" -> v * 24.0
            else -> v // hours
        }
    }

/** The anchor string for a fixed period: weekdays/days-of-month plus a time. */
private fun anchorOf(
    type: String,
    time: String,
    weekdays: List<String>,
    daysOfMonth: List<Int>,
): String = when (type) {
    "weekly" -> "${weekdays.sorted().joinToString(",")} $time"
    "monthly" -> "${daysOfMonth.sorted().joinToString(",")} $time"
    else -> time
}

/**
 * Period keys (`periodHours`, `periodResetAnchor`).
 *
 * Does NOT write `resetMode` — callers write that before calling, because
 * which types write it at all differs by type.
 */
private fun writePeriodDetails(obj: JSONObject, form: MetricForm) {
    hoursOf(form.periodValue, form.periodUnit)?.let { obj.put("periodHours", it) }
    if (form.resetMode == "fixed") {
        obj.put(
            "periodResetAnchor",
            anchorOf(
                form.fixedPeriodType, form.fixedPeriodTime,
                form.fixedPeriodWeekdays, form.fixedPeriodDaysOfMonth,
            ),
        )
    }
}

/** The metric's `config` JSON, exactly as both platforms must write it. */
fun MetricForm.toConfigJson(): String {
    val obj = JSONObject()
    when (inputType) {
        PanelInputType.NUMERIC, PanelInputType.INTEGER -> {
            obj.put("accumulate", accumulate)
            if (!allowDecimals) obj.put("allowDecimals", false)
            tapIncrement.toDoubleOrNull()?.let { obj.put("tapIncrement", it) }
            obj.put("entryMethod", entryMethod)
            if (entryMethod == "slider") {
                sliderMin.toDoubleOrNull()?.let { obj.put("min", it) }
                sliderMax.toDoubleOrNull()?.let { obj.put("max", it) }
                obj.put("sliderScale", sliderScale)
            }
            writeNumericGoal(obj, scaleThresholdBy = 1.0)
            obj.put("resetMode", resetMode)
            // VERBATIM — never rewritten. This used to force "timestamped"
            // whenever accumulate was on, while the reader trusted whatever
            // was stored: an explicit "until-changed" survived the read,
            // showed in the editor, and was silently flipped on save. What
            // the user set is what is written; semantics that depend on
            // accumulate read accumulate.
            obj.put("entryBehavior", entryBehavior)
            writePeriodDetails(obj, this)
        }

        PanelInputType.DURATION -> {
            obj.put("accumulate", accumulate)
            obj.put("entryBehavior", "timestamped")
            obj.put("resetMode", resetMode)
            writePeriodDetails(obj, this)
            // Same goal machinery as numerics, except thresholds are entered
            // in minutes and stored in seconds — the value domain.
            writeNumericGoal(obj, scaleThresholdBy = 60.0)
        }

        PanelInputType.ALARM -> {
            if (alarmItems.isNotEmpty()) obj.put("alarms", alarmsToJson(alarmItems))
            if (!alarmsOn) obj.put("alarmsOn", false)
            alarmMessage.trim().ifBlank { null }?.let { obj.put("alarmMessage", it) }
            alarmSound.trim().ifBlank { null }?.let { obj.put("alarmSound", it) }
            val snoozes = alarmSnooze.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }
            if (snoozes.isNotEmpty()) obj.put("snoozeMinutes", JSONArray(snoozes))
        }

        PanelInputType.REMINDER -> {
            // A single reminder keeps ONE item — extra rows from a manager
            // that was switched to single are dropped at save, as the form
            // shows only the first.
            val kept = if (reminderMode == "single") reminderItems.take(1) else reminderItems
            if (kept.isNotEmpty()) {
                obj.put("reminders", com.eumeter.ui.util.remindersToJson(kept))
            }
            obj.put("reminderMode", if (reminderMode == "manager") "manager" else "single")
            if (reminderClearWhenPassed) obj.put(com.eumeter.ui.time.REMINDER_CLEAR_WHEN_PASSED, true)
        }

        PanelInputType.BOOLEAN -> {
            obj.put("tapMode", tapMode)
            // Written for every toggle-mode boolean (only READ when
            // timestamped): gating the write on entryBehavior meant a trip
            // through until-changed and back silently ate the choice.
            if (tapMode == "toggle") obj.put("tapMeans", tapMeans)
            obj.put("resetMode", resetMode)
            obj.put("entryBehavior", entryBehavior) // always written
            if (resetMode != "none") writePeriodDetails(obj, this)
            when (boolGoalType) {
                "target" -> when (boolGoalValue) {
                    "true" -> obj.put("goalValue", true)
                    "false" -> obj.put("goalValue", false)
                }
                "count" -> boolGoalCount.toIntOrNull()?.let { obj.put("goalCount", it) }
                // This branch existed on the edit path but NOT the create path,
                // so a frequency goal was silently dropped at creation.
                "frequency" -> boolGoalFrequencyCount.toIntOrNull()?.let {
                    obj.put("goalFrequencyCount", it)
                    // Only persist target when false — true is the default.
                    if (boolGoalFrequencyTarget == "false") obj.put("goalFrequencyTarget", false)
                }
            }
        }

        PanelInputType.STRING, PanelInputType.SURVEY -> {
            satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
            obj.put("resetMode", resetMode)
            obj.put("entryBehavior", entryBehavior)
            writePeriodDetails(obj, this)
        }

        PanelInputType.MULTIPLE_CHOICE -> {
            obj.put("options", JSONArray().also { arr -> multipleChoiceOptions.forEach(arr::put) })
            satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
            obj.put("resetMode", resetMode)
            obj.put("entryBehavior", entryBehavior)
            writePeriodDetails(obj, this)
            if (allowFreeEntry) obj.put("allowFreeEntry", true)
        }

        PanelInputType.NOTE, PanelInputType.TODO -> {
            // Standing-note reset: editable up to the boundary, then the
            // content is logged (it already lives in entry history) and the
            // editor clears. "none" (the default) = never.
            obj.put("resetMode", resetMode)
            if (resetMode != "none") writePeriodDetails(obj, this)
            if (noteColourMode != "auto") obj.put("noteColourMode", noteColourMode)
            if (noteColourMode == "length") {
                obj.put("noteLengthFull", noteLengthFull.toIntOrNull() ?: 500)
            }
            if (inputType == PanelInputType.TODO && todoCleanup != "reset") {
                obj.put("todoCleanup", todoCleanup)
            }
        }

        // The length, the mode and the ring sound — what the alarm's form
        // holds for an alarm. Kept lengths and the link are set from the
        // panel's own sheet; as keys this form does not model they ride
        // through a save untouched.
        PanelInputType.TIMER -> {
            obj.put("timerMode", timerMode)
            obj.put(
                "timerSecs",
                com.eumeter.ui.time.parseTimerLength(timerLength) ?: com.eumeter.ui.time.TIMER_DEFAULT_SECS,
            )
            alarmSound.trim().ifBlank { null }?.let { obj.put("alarmSound", it) }
        }

        PanelInputType.SPACER, PanelInputType.ROOM, PanelInputType.WIDGET -> Unit
    }

    if (goalPeriodMode != "same") {
        obj.put("goalPeriodMode", goalPeriodMode)
        when (goalPeriodMode) {
            "rolling" -> hoursOf(goalPeriodValue, goalPeriodUnit)
                ?.let { obj.put("goalPeriodHours", it) }
            "fixed" -> obj.put(
                "goalPeriodAnchor",
                anchorOf(
                    goalPeriodFixedType, goalPeriodFixedTime,
                    goalPeriodFixedWeekdays, goalPeriodFixedDaysOfMonth,
                ),
            )
        }
    }
    if (displayName.isNotBlank()) obj.put("displayName", displayName.trim())
    if (!showValue) obj.put("showValue", false)
    if (exportAsFile) obj.put("exportAsFile", true)
    if (!tileChannels.isDefault) obj.put(TileChannels.KEY, tileChannels.toJson())
    goalExprJson?.let { g -> runCatching { JSONObject(g) }.getOrNull()?.let { obj.put(GOAL_EXPR_KEY, it) } }
    // Round-tripped whenever SET — it is only read when the metric resets,
    // but writing it conditionally meant "switch reset to never, save,
    // switch back" silently ate the configured value.
    if (resetValue.isNotBlank()) obj.put("resetValue", resetValue)
    // Keys this form has no field for, put back exactly as they were found.
    // Never overwrite a key the form just wrote: the edit is the newer
    // intent, and the carried copy is only there to preserve what the
    // editor could not show.
    for ((k, v) in unknownConfigKeys) if (!obj.has(k)) obj.put(k, v)
    return obj.toString()
}

/**
 * Config keys [toConfigJson] knows how to write.
 *
 * Anything outside this set is carried verbatim through an edit rather than
 * dropped — see [MetricForm.unknownConfigKeys]. Kept as a literal set (not
 * derived from a sample write) because which keys get written depends on the
 * metric's type and goal settings: a NUMERIC form emits none of the boolean
 * keys, so deriving the set from one form would treat the others as unknown
 * and duplicate them back.
 */
private val KNOWN_CONFIG_KEYS: Set<String> = setOf(
    // numeric / integer / duration
    "accumulate", "allowDecimals", "tapIncrement", "entryMethod",
    "min", "max", "sliderScale",
    // NOT here on purpose: the removed stopwatch/countdown keys ("timers",
    // "timerSound", "enableStopwatch", "enableCountdown", "countdownMinutes").
    // Nothing reads them any more; as unknown keys they ride through a save
    // untouched, so the lengths people set are still in the record.
    // goals (legacy key family)
    "goalValue", "goalDirection", "goalCheckMode", "goalCount", "goalType",
    "goalFrequencyCount", "goalFrequencyTarget",
    // boolean
    "tapMode", "tapMeans",
    // multiple choice
    "options", "allowFreeEntry", "satisfactionCount",
    // note / todo
    "noteColourMode", "noteLengthFull", "todoCleanup",
    // alarm
    "alarms", "alarmsOn", "alarmMessage", "alarmSound", "snoozeMinutes",
    // timer (its kept lengths and link are NOT here: the form has no field
    // for them, so they must ride through)
    "timerMode", "timerSecs",
    // reminders
    "reminders", "reminderMode", "clearWhenPassed",
    // periods
    "resetMode", "resetValue", "entryBehavior", "periodHours", "periodResetAnchor",
    "goalPeriodMode", "goalPeriodHours", "goalPeriodAnchor",
    // presentation
    "displayName", "showValue", "exportAsFile", TileChannels.KEY,
)

/** The config key of a built goal (docs/GOAL_LOGIC_SPEC.md); the evaluator reads the same one. */
private const val GOAL_EXPR_KEY = "goalExpr"

/** Numeric-family goal keys. [scaleThresholdBy] converts the entered unit to
 *  the stored one (durations are typed in minutes, stored in seconds). */
private fun MetricForm.writeNumericGoal(obj: JSONObject, scaleThresholdBy: Double) {
    when (numericGoalType) {
        "count" -> goalValue.toIntOrNull()?.let { obj.put("goalCount", it) }
        "threshold" -> {
            goalValue.toDoubleOrNull()?.let { obj.put("goalValue", it * scaleThresholdBy) }
            obj.put("goalDirection", goalDirection)
            obj.put("goalCheckMode", numericGoalSubtype)
        }
        "record" -> obj.put("goalType", "record-$numericGoalSubtype")
    }
}

/**
 * Read a stored metric back into its form.
 *
 * The inverse of [toConfigJson], and deliberately tolerant: a config written
 * by a newer build, or hand-edited, must still open in the editor rather than
 * refusing to. Unknown keys are ignored and missing ones fall back to the
 * same defaults a new metric starts from.
 */
fun metricFormOf(
    name: String,
    inputType: PanelInputType,
    config: String?,
    unit: String? = null,
    icon: String? = null,
    completeColorHex: String? = null,
    incompleteColorHex: String? = null,
    description: String? = null,
    groupTag: String? = null,
    tags: String? = null,
    surveyId: Long? = null,
    editLockMode: String? = null,
    editGraceMinutes: Int? = null,
): MetricForm {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())

    // INTEGER is stored, NUMERIC is shown — see MetricForm.storedInputType.
    val shownType = if (inputType == PanelInputType.INTEGER) PanelInputType.NUMERIC else inputType
    val allowDecimals = if (inputType == PanelInputType.INTEGER) false
        else cfg.optBoolean("allowDecimals", true)

    val periodHours = cfg.optDouble("periodHours", 24.0)
    val (periodValue, periodUnit) = periodOf(periodHours)

    val anchor = cfg.optString("periodResetAnchor", "").trim()
    val (fpType, fpWeekdays, fpDays, fpTime) = anchorParts(anchor)

    val goalPeriodHours = if (cfg.has("goalPeriodHours")) cfg.optDouble("goalPeriodHours") else null
    val (gpValue, gpUnit) = goalPeriodHours?.let { periodOf(it) } ?: ("48" to "hours")
    val gpAnchor = cfg.optString("goalPeriodAnchor", "").trim()
    val (gpType, gpWeekdays, gpDays, gpTime) = anchorParts(gpAnchor)

    val goalTypeRaw = cfg.optString("goalType", "")
    val numericGoalType = when {
        goalTypeRaw.startsWith("record-") -> "record"
        cfg.has("goalValue") -> "threshold"
        cfg.has("goalCount") -> "count"
        else -> "none"
    }
    val numericGoalSubtype = when (numericGoalType) {
        "record" -> goalTypeRaw.removePrefix("record-").ifBlank { "high" }
        "threshold" -> cfg.optString("goalCheckMode", "latest").ifBlank { "latest" }
        else -> "latest"
    }
    // Durations store threshold seconds but are entered in minutes.
    val thresholdScale = if (inputType == PanelInputType.DURATION) 60.0 else 1.0
    val goalValue = when (numericGoalType) {
        "threshold" -> cfg.optDouble("goalValue", 0.0).let { it / thresholdScale }.trimNumber()
        "count" -> cfg.optInt("goalCount", 0).takeIf { it != 0 }?.toString().orEmpty()
        else -> ""
    }

    val boolGoalType = when {
        shownType != PanelInputType.BOOLEAN -> ""
        cfg.has("goalFrequencyCount") -> "frequency"
        cfg.has("goalCount") -> "count"
        cfg.opt("goalValue") is Boolean -> "target"
        else -> ""
    }

    return MetricForm(
        name = name,
        inputType = shownType,
        surveyId = surveyId ?: -1L,
        unit = unit.orEmpty(),
        icon = icon.orEmpty(),
        completeColorHex = completeColorHex.orEmpty(),
        incompleteColorHex = incompleteColorHex.orEmpty(),
        description = description.orEmpty(),
        groupTag = groupTag.orEmpty(),
        tags = tags.orEmpty(),
        displayName = cfg.optString("displayName", ""),

        tapIncrement = cfg.optDouble("tapIncrement", 1.0).trimNumber(),
        accumulate = cfg.optBoolean("accumulate", true),
        allowDecimals = allowDecimals,
        entryMethod = cfg.optString("entryMethod", "slider").ifBlank { "slider" },
        sliderMin = cfg.optDouble("min", 0.0).trimNumber(),
        sliderMax = cfg.optDouble("max", 100.0).trimNumber(),
        sliderScale = cfg.optString("sliderScale", "linear").ifBlank { "linear" },
        numericGoalType = if (shownType == PanelInputType.BOOLEAN) "none" else numericGoalType,
        numericGoalSubtype = numericGoalSubtype,
        goalValue = goalValue,
        goalDirection = cfg.optString("goalDirection", "over").ifBlank { "over" },
        goalCheckMode = cfg.optString("goalCheckMode", "latest").ifBlank { "latest" },

        tapMode = cfg.optString("tapMode", "toggle").ifBlank { "toggle" },
        tapMeans = cfg.optString("tapMeans", "true").ifBlank { "true" },
        boolGoalType = boolGoalType,
        boolGoalValue = if (boolGoalType == "target") cfg.optBoolean("goalValue").toString() else "",
        boolGoalCount = if (boolGoalType == "count") cfg.optInt("goalCount").toString() else "",
        boolGoalFrequencyCount =
            if (boolGoalType == "frequency") cfg.optInt("goalFrequencyCount").toString() else "",
        boolGoalFrequencyTarget = cfg.optBoolean("goalFrequencyTarget", true).toString(),

        satisfactionCount = cfg.optInt("satisfactionCount", 0).takeIf { it != 0 }?.toString().orEmpty(),
        multipleChoiceOptions = cfg.optJSONArray("options").toStringList(),
        allowFreeEntry = cfg.optBoolean("allowFreeEntry", false),

        // The WHOLE config string, not the bare array: both parsers read
        // their array out of a config OBJECT — handing them "[…]" failed
        // JSONObject parsing and silently produced zero rows, so editing an
        // existing alarm metric opened with its schedule list empty.
        alarmItems = parseAlarmEditItems(cfg.toString()),
        reminderItems = parseReminderEditItems(cfg.toString()),
        reminderMode = com.eumeter.ui.time.reminderMode(cfg.toString()),
        reminderClearWhenPassed = com.eumeter.ui.time.reminderClearsWhenPassed(cfg.toString()),
        alarmsOn = cfg.optBoolean("alarmsOn", true),
        alarmMessage = cfg.optString("alarmMessage", ""),
        alarmSound = cfg.optString("alarmSound", ""),
        timerMode = com.eumeter.ui.time.timerMode(cfg.toString()),
        timerLength = com.eumeter.ui.time.formatTimerClock(com.eumeter.ui.time.timerSecs(cfg.toString())),
        alarmSnooze = cfg.optJSONArray("snoozeMinutes")
            ?.let { arr -> (0 until arr.length()).joinToString(",") { arr.optInt(it).toString() } }
            ?: "10",

        noteColourMode = cfg.optString("noteColourMode", "auto").ifBlank { "auto" },
        noteLengthFull = cfg.optInt("noteLengthFull", 500).toString(),
        todoCleanup = cfg.optString("todoCleanup", "reset").ifBlank { "reset" },

        resetMode = effectiveResetMode(cfg, shownType),
        resetValue = cfg.optString("resetValue", ""),
        periodValue = periodValue,
        periodUnit = periodUnit,
        fixedPeriodType = fpType,
        fixedPeriodTime = fpTime,
        fixedPeriodWeekdays = fpWeekdays,
        fixedPeriodDaysOfMonth = fpDays,
        entryBehavior = effectiveEntryBehavior(cfg, shownType),

        goalPeriodMode = when {
            cfg.optString("goalPeriodMode", "").isNotBlank() -> cfg.optString("goalPeriodMode")
            goalPeriodHours != null -> "rolling"
            gpAnchor.isNotBlank() -> "fixed"
            else -> "same"
        },
        goalPeriodValue = gpValue,
        goalPeriodUnit = gpUnit,
        goalPeriodFixedType = gpType,
        goalPeriodFixedTime = gpTime,
        goalPeriodFixedWeekdays = gpWeekdays,
        goalPeriodFixedDaysOfMonth = gpDays,

        editLockMode = editLockMode?.ifBlank { null } ?: "GRACE_WINDOW",
        editGraceMinutes = (editGraceMinutes ?: 5).toString(),

        showValue = cfg.optBoolean("showValue", true),
        exportAsFile = cfg.optBoolean("exportAsFile", false),

        // Anything this form has no field for rides along so that saving the
        // metric does not delete it — see [MetricForm.unknownConfigKeys].
        tileChannels = TileChannels.fromJson(cfg.optJSONObject(TileChannels.KEY)),
        goalExprJson = cfg.optJSONObject(GOAL_EXPR_KEY)?.toString(),
        unknownConfigKeys = unknownConfigKeysOf(config),
    )
}

/**
 * Config keys [toConfigJson] does not model, extracted for carry-through.
 * EVERY path that builds a [MetricForm] for an EXISTING metric must feed
 * this into [MetricForm.unknownConfigKeys] — the Android bridge skipped it,
 * and one visit to the phone's editor deleted every unmodelled key, live
 * goalExpr expressions included.
 */
fun unknownConfigKeysOf(config: String?): Map<String, Any> {
    val cfg = runCatching { JSONObject(config ?: return emptyMap()) }
        .getOrNull() ?: return emptyMap()
    return buildMap {
        for (key in cfg.keys()) {
            if (key in KNOWN_CONFIG_KEYS) continue
            // The built goal is the form's own ([MetricForm.goalExprJson]) when it
            // is an object; anything else under that key is not ours to read and
            // rides through like every other unknown.
            if (key == GOAL_EXPR_KEY && cfg.opt(key) is JSONObject) continue
            put(key, cfg.get(key))
        }
    }
}

/** Hours back into the largest unit that expresses them exactly. */
private fun periodOf(hours: Double): Pair<String, String> = when {
    hours < 1.0 -> (hours * 60.0).trimNumber() to "minutes"
    hours % 24.0 == 0.0 && hours >= 24.0 -> (hours / 24.0).trimNumber() to "days"
    else -> hours.trimNumber() to "hours"
}

/** An anchor string back into (type, weekdays, days-of-month, time). */
private fun anchorParts(anchor: String): AnchorParts {
    if (anchor.isBlank()) return AnchorParts("daily", listOf("MON"), listOf(1), "04:00")
    val parts = anchor.split(" ").filter { it.isNotBlank() }
    if (parts.size < 2) return AnchorParts("daily", listOf("MON"), listOf(1), parts.firstOrNull() ?: "04:00")
    val head = parts[0]
    val time = parts[1]
    val days = head.split(",").mapNotNull { it.trim().toIntOrNull() }
    return if (days.isNotEmpty()) {
        AnchorParts("monthly", listOf("MON"), days, time)
    } else {
        AnchorParts("weekly", head.split(",").map { it.trim() }.filter { it.isNotEmpty() }, listOf(1), time)
    }
}

private data class AnchorParts(
    val type: String,
    val weekdays: List<String>,
    val daysOfMonth: List<Int>,
    val time: String,
)

/** Numbers in a form are text: show 5 rather than 5.0. */
private fun Double.trimNumber(): String =
    if (this == toLong().toDouble()) toLong().toString() else toString()

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).map { optString(it) }
}

/** A reminder panel that IS one reminder (not a manager of a set). */
val MetricForm.isSingleReminder: Boolean
    get() = inputType == PanelInputType.REMINDER && reminderMode != "manager"

/**
 * The single reminder's words carried into its name, and its automatic
 * name into its words when there are none — so the one field is both,
 * and the engines (which drop a wordless item) always have words to show.
 */
fun MetricForm.withSingleReminderNamed(): MetricForm {
    val item = reminderItems.firstOrNull() ?: com.eumeter.ui.util.ReminderEditItem()
    val time = com.eumeter.ui.util.firstAlarmTime(item.allSchedules)
    val words = com.eumeter.ui.time.singleReminderName(item.text, time)
    return copy(name = words, reminderItems = listOf(item.copy(text = words)))
}
