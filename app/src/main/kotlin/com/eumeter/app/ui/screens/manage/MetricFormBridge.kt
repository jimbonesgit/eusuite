package com.eumeter.app.ui.screens.manage

import com.eumeter.app.ui.toPanelInputType
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.toConfigJson

/**
 * The Android form state, as the SHARED metric codec sees it.
 *
 * [CreateMetricUiState] stays what the screens bind to — it carries screen
 * concerns (isSaving, error, targetPanelId) and the ROOM-creation fields,
 * which are not part of a metric's config and are handled by the room flow.
 * Everything that IS a metric's config now crosses into :ui-core's
 * [MetricForm] and is written there.
 *
 * Why bother: buildConfig existed twice in this package — once in
 * CreateMetricViewModel, once in MetricDetailViewModel — and the copies had
 * drifted. The create path was missing the boolean "frequency" goal branch,
 * so a frequency goal set while CREATING a metric was silently discarded and
 * then worked the moment the metric was edited. Both paths now go through one
 * definition, which the desktop editor shares, so the three cannot disagree.
 */
fun CreateMetricUiState.toMetricForm(
    /** The metric's STORED config, when editing an existing one — carries
     *  every key this form has no field for through the save untouched.
     *  Omitting it here was the bug: the shared codec's escape hatch
     *  (unknownConfigKeys) existed and the phone simply never used it, so
     *  a phone edit deleted goalExpr and every other unmodelled key. */
    existingConfig: String? = null,
): MetricForm = MetricForm(
    name = name,
    inputType = inputType.toPanelInputType(),
    surveyId = surveyId,
    unit = unit,
    icon = icon,
    completeColorHex = completeColorHex,
    incompleteColorHex = incompleteColorHex,
    description = description,
    groupTag = groupTag,
    tags = tags,
    displayName = displayName,

    tapIncrement = tapIncrement,
    accumulate = accumulate,
    allowDecimals = allowDecimals,
    entryMethod = entryMethod,
    sliderMin = sliderMin,
    sliderMax = sliderMax,
    sliderScale = sliderScale,
    numericGoalType = numericGoalType,
    numericGoalSubtype = numericGoalSubtype,
    goalValue = goalValue,
    goalDirection = goalDirection,
    goalCheckMode = goalCheckMode,
    timerMode = timerMode,
    countdownMinutes = countdownMinutes,

    tapMode = tapMode,
    tapMeans = tapMeans,
    boolGoalType = boolGoalType,
    boolGoalValue = boolGoalValue,
    boolGoalCount = boolGoalCount,
    boolGoalFrequencyCount = boolGoalFrequencyCount,
    boolGoalFrequencyTarget = boolGoalFrequencyTarget,

    satisfactionCount = satisfactionCount,
    multipleChoiceOptions = multipleChoiceOptions,
    allowFreeEntry = allowFreeEntry,

    timerPresets = timerPresets,
    timerSound = timerSound,
    alarmItems = alarmItems,
    alarmsOn = alarmsOn,
    alarmMessage = alarmMessage,
    alarmSound = alarmSound,
    alarmSnooze = alarmSnooze,
    reminderItems = reminderItems,
    reminderMode = reminderMode,
    reminderClearWhenPassed = reminderClearWhenPassed,

    noteColourMode = noteColourMode,
    noteLengthFull = noteLengthFull,
    todoCleanup = todoCleanup,

    resetMode = resetMode,
    resetValue = resetValue,
    periodValue = periodValue,
    periodUnit = periodUnit,
    fixedPeriodType = fixedPeriodType,
    fixedPeriodTime = fixedPeriodTime,
    fixedPeriodWeekdays = fixedPeriodWeekdays,
    fixedPeriodDaysOfMonth = fixedPeriodDaysOfMonth,
    entryBehavior = entryBehavior,

    goalPeriodMode = goalPeriodMode,
    goalPeriodValue = goalPeriodValue,
    goalPeriodUnit = goalPeriodUnit,
    goalPeriodFixedType = goalPeriodFixedType,
    goalPeriodFixedTime = goalPeriodFixedTime,
    goalPeriodFixedWeekdays = goalPeriodFixedWeekdays,
    goalPeriodFixedDaysOfMonth = goalPeriodFixedDaysOfMonth,

    showValue = showValue,
    exportAsFile = exportAsFile,

    unknownConfigKeys = com.eumeter.ui.model.unknownConfigKeysOf(existingConfig),
)

/** This form state's metric `config` JSON — the shared definition. */
fun CreateMetricUiState.buildSharedConfig(existingConfig: String? = null): String =
    toMetricForm(existingConfig).toConfigJson()
