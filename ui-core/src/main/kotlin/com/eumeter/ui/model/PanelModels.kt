package com.eumeter.ui.model

/**
 * Platform-neutral shapes the shared home surface renders.
 *
 * These deliberately mirror the Android `domain.model` types field-for-field
 * rather than replacing them: :app keeps its Room-backed domain models and
 * adapts them at the edge, :desktop builds these straight from the export
 * JSON rows. Neither side's storage leaks into the renderer, and the renderer
 * is the one place the home's rules live.
 *
 * Only what the HOME SURFACE reads is modelled here. Persistence concerns
 * (edit locks, sync ancestry, writer ids) stay on the platform types.
 */

/** How a metric is captured — drives which panel content renders. */
enum class PanelInputType {
    BOOLEAN, NUMERIC, INTEGER, STRING, MULTIPLE_CHOICE, SURVEY,
    SPACER, NOTE, ROOM, DURATION, ALARM, TODO, REMINDER, WIDGET, TIMER;

    /** The kind's name as the user sees it (the phone's Metric.InputType.displayName). */
    val displayName: String get() = when (this) {
        BOOLEAN -> "Yes / No"
        NUMERIC, INTEGER -> "Number"
        STRING -> "Text Entry"
        MULTIPLE_CHOICE -> "Multiple Choice"
        SURVEY -> "Survey"
        SPACER -> "Spacer"
        WIDGET -> "Widget"
        NOTE -> "Standing Note"
        TODO -> "To-do list"
        ROOM -> "Room"
        DURATION -> "Duration"
        ALARM -> "Alarm"
        TIMER -> "Timer"
        REMINDER -> "Reminder"
    }

    /** Something is recorded in it. A widget, a gap and a room's door are tiles with nothing to count, not metrics. */
    val holdsEntries: Boolean get() = this != WIDGET && this != SPACER && this != ROOM

    /** NOTE-like: markdown documents whose entries are text versions.
     *  Standing notes and to-do lists share storage, editor, resets,
     *  projections and always-editability; TODO adds carry-over resets
     *  (completed tasks clear, unchecked carry) and progress colour. */
    val isNoteLike: Boolean get() = this == NOTE || this == TODO
}

/** A metric as the home surface needs it. */
data class PanelMetric(
    val id: Long = 0,
    val name: String,
    val inputType: PanelInputType,
    val surveyId: Long? = null,
    val config: String? = null,
    val unit: String? = null,
    val icon: String? = null,
    // Two-slot colour model (see docs/design-system/COLOUR.md).
    val completeColorHex: String? = null,
    val incompleteColorHex: String? = null,
    val description: String? = null,
    val groupTag: String? = null,
    val tags: String? = null,
    val isArchived: Boolean = false,
    /** JSON array of {event, timestamp, from?, to?} — the metric's own
     *  history of being created, archived, unarchived or retyped. The log
     *  renders these as lifecycle rows. */
    val lifecycleLog: String? = null,
    /** How long this metric's entries stay editable. "ALWAYS_EDITABLE" means
     *  no window at all; anything else uses [editGraceMinutes]. */
    val editLockMode: String? = null,
    /** Minutes an entry stays editable after it was logged. Null = 5. */
    val editGraceMinutes: Int? = null,
    /** The metric's portable name, the same on every device; null where the
     *  host has not filled it in (the phone names its metrics by Room id). */
    val uid: String? = null,
)

/** One recorded value. */
data class PanelEntry(
    val id: Long = 0,
    val metricId: Long,
    val timestamp: Long,
    val valueNumeric: Double? = null,
    val valueInt: Long? = null,
    val valueBool: Boolean? = null,
    val valueText: String? = null,
    val note: String? = null,
    val isSummary: Boolean = false,
    /** Auto-written at each period boundary; never a real user entry.
     *  A reset is the CURRENT state (the period was cleared) but is not a
     *  version in history — see [liveEntry]. */
    val isReset: Boolean = false,
    val isBackfill: Boolean = false,
    val tags: String? = null,
    val sessionId: Long? = null,
    val tzOffsetMin: Int? = null,
    val uid: String? = null,
    /** Set once this entry's edit window was closed for good — a locked
     *  entry is never editable again, whatever the grace window says. */
    val editLockedAt: Long? = null,
)

/** A panel's placement on the grid. */
data class PanelBox(
    val id: Long = 0,
    val gridCol: Int,
    val gridRow: Int,
    val gridColSpan: Int = 1,
    val gridRowSpan: Int = 1,
    /**
     * Home page this panel lives on. 0 = the default (and initially only) page.
     * Pages exist implicitly: the set of pages is the set of distinct gridPage
     * values among top-level panels, so an emptied page simply disappears.
     * Values may be negative (pages added to the left of the default).
     */
    val gridPage: Int = 0,
    val displayConfig: String = "{}",
    val sortOrder: Int = 0,
    val parentPanelId: Long? = null,
    val positionInParent: Int = 0,
    /** Room this panel belongs to; null = the main home grid. */
    val roomId: Long? = null,
    /** Drawer surface this panel sits on (FILING_CABINET_SPEC.md §3); null = the record's home grid. */
    val drawerUid: String? = null,
)

/**
 * Goal evaluation for one metric or panel (see docs/SATURATION_SPEC.md).
 */
data class GoalResult(
    val saturation: Float,
    val met: Boolean,
    val dimState: Boolean,
) {
    companion object {
        val UNMET = GoalResult(saturation = 0f, met = false, dimState = false)
        val MET   = GoalResult(saturation = 1f, met = true,  dimState = false)
        val DIM   = GoalResult(saturation = 0.85f, met = true, dimState = true)
    }
}

/**
 * How much of its colour a goal keeps when it is met over its window but not
 * yet done in the current period. A matter of colour only: no figure is ever
 * multiplied by it (2026-12-08, a met goal printed "85%").
 */
const val GOAL_DIM = 0.85f

/** A panel together with everything drawn inside it. */
data class PanelWithContent(
    val panel: PanelBox,
    val metrics: List<PanelMetric> = emptyList(),
    /** Genuine latest entry per metric — resets INCLUDED. Consumers must go
     *  through [liveEntry] rather than pre-filtering resets away, or a cleared
     *  period redisplays its stale pre-reset value. */
    val latestEntries: Map<Long, PanelEntry?> = emptyMap(),
    val periodTotals: Map<Long, Double> = emptyMap(),
    /** Entry count within the period for STRING / MULTIPLE_CHOICE satisfaction. */
    val periodCounts: Map<Long, Int> = emptyMap(),
    /** Per-metric goal satisfaction. */
    val metricSatisfied: Map<Long, Boolean> = emptyMap(),
    /** Aggregate goal satisfaction for multi-metric panels. */
    val compoundSatisfied: Boolean = false,
    /**
     * Per-metric goal saturation in [0.0, 1.0]. Absent key means the metric
     * has no goal configured — renderers fall back to activity-based colour.
     */
    val metricSaturation: Map<Long, Float> = emptyMap(),
    /** Aggregate saturation for multi-metric panels. 0f when there are none. */
    val compoundSaturation: Float = 0f,
    /** True when each metric has >=1 user entry in its current reset period.
     *  Drives dimmed-vs-full colour. */
    val metricActiveThisPeriod: Map<Long, Boolean> = emptyMap(),
    /** Compound "active this period" — mirrors [compoundSatisfied] for activity. */
    val compoundActiveThisPeriod: Boolean = true,
    /** Child panels nested inside this compound panel, by positionInParent. */
    val childPanels: List<PanelWithContent> = emptyList(),
    /** Display positions for this panel's direct metrics (metricId -> position). */
    val metricPositions: Map<Long, Int> = emptyMap(),
    /**
     * Per-metric dim signal: the goal is met over its window but no qualifying
     * entry exists in the current reset period. UI-only — never persisted,
     * never an analytic signal.
     */
    val metricDimState: Map<Long, Boolean> = emptyMap(),
    /**
     * THE REAL PROGRESS WHERE THE COLOUR IS DIMMED. [metricSaturation] is a
     * colour: a goal met over its window but not yet done this period is drawn
     * at 0.85 of it. That 0.85 was also the only figure anything could print,
     * so a met goal read "85%" (2026-12-08). A metric has a key here only when
     * its colour was dimmed; the value is its progress as it is (1.0 for a met
     * goal). Whatever PRINTS a figure reads [progressOf], never the colour.
     */
    val metricProgress: Map<Long, Float> = emptyMap(),
    /** Layer-2 panel goal, when displayConfig carries a `panelGoalExpr`. */
    val panelGoalResult: GoalResult? = null,
    /**
     * Per-metric fill (docs/TILE_COLOUR_CHANNELS.md): the tile body painted
     * to a fraction from one edge. Only metrics whose person turned a fill on
     * have a key; every other tile draws as it always has.
     */
    val metricFill: Map<Long, TileFill> = emptyMap(),
    /**
     * A COMPOUND tile's own look, when its person set one (`tileChannels` in
     * its displayConfig). Null for every other tile: the face is then drawn
     * from the goal exactly as it always was.
     */
    val tileLook: TileLook? = null,
)

/** A metric's goal progress as a figure may print it: the colour's level, without the dim ([PanelWithContent.metricProgress]). */
fun PanelWithContent.progressOf(metricId: Long): Float? = metricProgress[metricId] ?: metricSaturation[metricId]

/** All metric IDs in this panel and recursively in all nested child panels. */
fun PanelWithContent.allMetricIds(): Set<Long> =
    metrics.map { it.id }.toSet() + childPanels.flatMap { it.allMetricIds() }

/** All metric IDs across top-level panels, including all nested children. */
fun List<PanelWithContent>.allMetricIds(): Set<Long> =
    flatMap { it.allMetricIds() }.toHashSet()

/** Drawer identity for a drawer/cabinet door panel (FILING_CABINET_SPEC.md §10). */
data class DrawerDoorInfo(
    val name: String,
    /** Notes and drawers inside, when known. */
    val count: Int? = null,
    val isCabinet: Boolean = false,
)

/** Room identity for a door panel. */
data class RoomDoorInfo(
    val name: String,
    val bannerColorHex: String? = null,
    /** The person's OWN session runs here (another person's never counts — see [othersRunning]). */
    val sessionActive: Boolean = false,
    val sessionPaused: Boolean = false,
    /** Other people's sessions running here at the same time (shared rooms; view only). */
    val othersRunning: Int = 0,
)

// The tile look's plain values (docs/TILE_COLOUR_CHANNELS.md). Here, not in TileChannels.kt, because eutime,
// eumessages, eufiles and euweather compile this file alone and must not pull in eumeter's goal engine.

/** Which edge a fill grows from. The person's choice; left is the default. */
enum class FillFrom(val key: String, val label: String) {
    LEFT("left", "Left to right"),
    RIGHT("right", "Right to left"),
    BOTTOM("bottom", "Bottom to top"),
    TOP("top", "Top to bottom");

    companion object {
        fun of(key: String?): FillFrom = entries.firstOrNull { it.key == key } ?: LEFT
    }
}

/** What a tile's fill is right now: how far, and from which edge. */
data class TileFill(val fraction: Float, val from: FillFrom = FillFrom.LEFT)

/** The channel values for one tile. A null member leaves that channel as the engine drew it. */
data class TileLook(
    val saturation: Float? = null,
    val fill: TileFill? = null,
    /** What [saturation] reads without the goal's dim, when that differs: the figure to print (2026-12-08). */
    val progress: Float? = null,
)
