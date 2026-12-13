package com.eumeter.app.ui

import com.eumeter.app.data.time.AlarmEngine
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.screens.home.HomeViewModel
import com.eumeter.ui.goal.followingTileGoal
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.SliderState
import com.eumeter.ui.time.PendingFire
import androidx.compose.ui.graphics.Color
import com.eumeter.ui.util.completeColor as sharedCompleteColor
import com.eumeter.ui.util.incompleteColor as sharedIncompleteColor
import com.eumeter.ui.util.activeColor as sharedActiveColor
import com.eumeter.ui.util.label as sharedLabel

/**
 * THE EDGE between :app's Room-backed domain models and the shared renderer.
 *
 * :ui-core's model doc always described this arrangement — "'.app' keeps its
 * Room-backed domain models and adapts them at the edge" — but with the panel
 * renderer duplicated into :app there was nothing to adapt TO, so the edge was
 * never built. It is built here.
 *
 * Why adapt rather than simply swap the types: the domain models carry
 * PERSISTENCE concerns the home surface has no business reading — edit locks,
 * grace windows, createdAt — and [Metric.InputType] additionally carries the
 * user-facing copy shown in the type picker (displayName, description). The
 * shared models carry only what gets DRAWN. Keeping that boundary is what
 * stops storage decisions leaking into the renderer, so the conversion is
 * deliberately one-way and lossy in exactly that direction.
 *
 * The mapping is field-for-field and total: every shared field has a domain
 * counterpart of the same name and type, which is why these read as plumbing.
 * That is the point — if this file ever needs a real decision in it, the two
 * model sets have drifted and that is the bug to fix.
 */

// ── Metric ──────────────────────────────────────────────────────────────────

fun Metric.InputType.toPanelInputType(): PanelInputType = when (this) {
    Metric.InputType.BOOLEAN         -> PanelInputType.BOOLEAN
    Metric.InputType.NUMERIC         -> PanelInputType.NUMERIC
    Metric.InputType.INTEGER         -> PanelInputType.INTEGER
    Metric.InputType.STRING          -> PanelInputType.STRING
    Metric.InputType.MULTIPLE_CHOICE -> PanelInputType.MULTIPLE_CHOICE
    Metric.InputType.SURVEY          -> PanelInputType.SURVEY
    Metric.InputType.SPACER          -> PanelInputType.SPACER
    Metric.InputType.WIDGET          -> PanelInputType.WIDGET
    Metric.InputType.NOTE            -> PanelInputType.NOTE
    Metric.InputType.ROOM            -> PanelInputType.ROOM
    Metric.InputType.DURATION        -> PanelInputType.DURATION
    Metric.InputType.ALARM           -> PanelInputType.ALARM
    Metric.InputType.TIMER           -> PanelInputType.TIMER
    Metric.InputType.TODO            -> PanelInputType.TODO
    Metric.InputType.REMINDER        -> PanelInputType.REMINDER
}

fun PanelInputType.toDomainInputType(): Metric.InputType = when (this) {
    PanelInputType.BOOLEAN         -> Metric.InputType.BOOLEAN
    PanelInputType.NUMERIC         -> Metric.InputType.NUMERIC
    PanelInputType.INTEGER         -> Metric.InputType.INTEGER
    PanelInputType.STRING          -> Metric.InputType.STRING
    PanelInputType.MULTIPLE_CHOICE -> Metric.InputType.MULTIPLE_CHOICE
    PanelInputType.SURVEY          -> Metric.InputType.SURVEY
    PanelInputType.SPACER          -> Metric.InputType.SPACER
    PanelInputType.WIDGET          -> Metric.InputType.WIDGET
    PanelInputType.NOTE            -> Metric.InputType.NOTE
    PanelInputType.ROOM            -> Metric.InputType.ROOM
    PanelInputType.DURATION        -> Metric.InputType.DURATION
    PanelInputType.ALARM           -> Metric.InputType.ALARM
    PanelInputType.TIMER           -> Metric.InputType.TIMER
    PanelInputType.TODO            -> Metric.InputType.TODO
    PanelInputType.REMINDER        -> Metric.InputType.REMINDER
}

fun Metric.toPanelMetric(): PanelMetric = PanelMetric(
    id                 = id,
    name               = name,
    inputType          = inputType.toPanelInputType(),
    surveyId           = surveyId,
    config             = config,
    unit               = unit,
    icon               = icon,
    completeColorHex   = completeColorHex,
    incompleteColorHex = incompleteColorHex,
    description        = description,
    groupTag           = groupTag,
    tags               = tags,
    isArchived         = isArchived,
    lifecycleLog       = lifecycleLog,
    editLockMode       = editLockMode.name,
    editGraceMinutes   = editGraceMinutes,
)

fun List<Metric>.toPanelMetrics(): List<PanelMetric> = map { it.toPanelMetric() }

// ── Domain-typed conveniences ───────────────────────────────────────────────
//
// The colour and label rules live in :ui-core on [PanelMetric], because the
// renderer is where they belong. But :app has ~40 call sites holding a domain
// [Metric] — pickers, the log, the widgets — that legitimately want the SAME
// answer. These delegate rather than reimplement, so there is still exactly one
// definition of what a metric's colour and label are; converting at every call
// site instead would be noise, and reimplementing would recreate the drift this
// whole change exists to remove.

/** @see com.eumeter.ui.util.completeColor */
fun Metric.completeColor(): Color = toPanelMetric().sharedCompleteColor()

/** @see com.eumeter.ui.util.incompleteColor */
fun Metric.incompleteColor(): Color = toPanelMetric().sharedIncompleteColor()

/** @see com.eumeter.ui.util.activeColor */
fun Metric.activeColor(goalMet: Boolean): Color = toPanelMetric().sharedActiveColor(goalMet)

/** @see com.eumeter.ui.util.label */
fun Metric.label(): String = toPanelMetric().sharedLabel()

// ── Entry ───────────────────────────────────────────────────────────────────

fun MetricEntry.toPanelEntry(): PanelEntry = PanelEntry(
    id           = id,
    metricId     = metricId,
    timestamp    = timestamp,
    valueNumeric = valueNumeric,
    valueInt     = valueInt,
    valueBool    = valueBool,
    valueText    = valueText,
    note         = note,
    isSummary    = isSummary,
    isReset      = isReset,
    isBackfill   = isBackfill,
    tags         = tags,
    sessionId    = sessionId,
    tzOffsetMin  = tzOffsetMin,
    uid          = uid,
    editLockedAt = editLockedAt,
)

// ── Goal result ─────────────────────────────────────────────────────────────

fun com.eumeter.app.domain.model.GoalResult.toShared(): com.eumeter.ui.model.GoalResult =
    com.eumeter.ui.model.GoalResult(
        saturation = saturation,
        met        = met,
        dimState   = dimState,
    )

// ── Panel ───────────────────────────────────────────────────────────────────

fun Panel.toPanelBox(): PanelBox = PanelBox(
    id               = id,
    gridCol          = gridCol,
    gridRow          = gridRow,
    gridColSpan      = gridColSpan,
    gridRowSpan      = gridRowSpan,
    gridPage         = gridPage,
    displayConfig    = displayConfig,
    sortOrder        = sortOrder,
    parentPanelId    = parentPanelId,
    positionInParent = positionInParent,
    roomId           = roomId,
    drawerUid        = drawerUid,
)

/** Recursive: child panels convert with their parent, as the renderer draws them. */
fun PanelWithMetrics.toPanelWithContent(): PanelWithContent = PanelWithContent(
    panel                   = panel.toPanelBox(),
    metrics                 = metrics.toPanelMetrics(),
    latestEntries           = latestEntries.mapValues { (_, e) -> e?.toPanelEntry() },
    periodTotals            = periodTotals,
    periodCounts            = periodCounts,
    metricSatisfied         = metricSatisfied,
    compoundSatisfied       = compoundSatisfied,
    metricSaturation        = metricSaturation,
    compoundSaturation      = compoundSaturation,
    metricActiveThisPeriod  = metricActiveThisPeriod,
    compoundActiveThisPeriod = compoundActiveThisPeriod,
    childPanels             = childPanels.map { it.toPanelWithContent() },
    metricPositions         = metricPositions,
    metricDimState          = metricDimState,
    metricProgress          = metricProgress,
    panelGoalResult         = panelGoalResult?.toShared(),
    metricFill              = metricFill,
    tileLook                = tileLook,
    // A compound tile with a built goal is drawn by it: the engine works it out
    // beside the rule and leaves the choice to whoever draws (ui-core goal/GoalRecord).
).followingTileGoal()

// ── Transient UI state ──────────────────────────────────────────────────────

fun HomeViewModel.SliderState.toShared(): SliderState =
    SliderState(
        metricId  = metricId,
        value     = value,
        min       = min,
        max       = max,
        isInteger = isInteger,
        unit      = unit,
    )

fun AlarmEngine.PendingFire.toShared(): PendingFire =
    PendingFire(
        metricId    = metricId,
        firedAt     = firedAt,
        timeLabel   = timeLabel,
        snoozeTimes = snoozeTimes,
        snoozedUntil = snoozedUntil,
    )
