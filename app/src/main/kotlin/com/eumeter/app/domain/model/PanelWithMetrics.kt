package com.eumeter.app.domain.model

data class PanelWithMetrics(
    val panel: Panel,
    val metrics: List<Metric>,
    val latestEntries: Map<Long, MetricEntry?> = emptyMap(),
    val periodTotals: Map<Long, Double> = emptyMap(),
    /** Entry count within the period for STRING / MULTIPLE_CHOICE satisfaction check (I4). */
    val periodCounts: Map<Long, Int> = emptyMap(),
    /** Per-metric goal satisfaction (I5). */
    val metricSatisfied: Map<Long, Boolean> = emptyMap(),
    /** Aggregate goal satisfaction state for multi-metric panels (I5). */
    val compoundSatisfied: Boolean = false,
    /**
     * Per-metric goal saturation in [0.0, 1.0] (see docs/SATURATION_SPEC.md). Absent key
     * means the metric has no goal configured — renderers fall back to activity-based colour.
     */
    val metricSaturation: Map<Long, Float> = emptyMap(),
    /** Aggregate goal saturation for multi-metric panels. 0f when the panel has no metrics. */
    val compoundSaturation: Float = 0f,
    /** True when each metric has ≥1 user entry in its current reset period. Drives dimmed-vs-full colour. */
    val metricActiveThisPeriod: Map<Long, Boolean> = emptyMap(),
    /** Compound "active this period" — mirrors compoundSatisfied logic but for activity. */
    val compoundActiveThisPeriod: Boolean = true,    /** Child panels nested inside this compound panel, sorted by positionInParent. */
    val childPanels: List<PanelWithMetrics> = emptyList(),
    /** Unified display positions for this panel’s direct metrics (metricId → positionInParent). */
    val metricPositions: Map<Long, Int> = emptyMap(),
    /**
     * Per-metric dim signal from [GoalResult.dimState]. True when the goal is met over the
     * goal window but no qualifying entry has been made in the current reset period.
     * UI-only — never persisted, never used as an analytic signal.
     */
    val metricDimState: Map<Long, Boolean> = emptyMap(),
    /** The real progress of each metric whose colour is dimmed (ui-core PanelWithContent.metricProgress; 2026-12-08). */
    val metricProgress: Map<Long, Float> = emptyMap(),
    /**
     * Layer-2 panel-goal result when the compound panel's displayConfig contains a
     * `panelGoalExpr` key. `null` when no panel-level goal is configured.
     */
    val panelGoalResult: GoalResult? = null,
    /** Per-metric fill, for metrics whose person turned one on (docs/TILE_COLOUR_CHANNELS.md). */
    val metricFill: Map<Long, com.eumeter.ui.model.TileFill> = emptyMap(),
    /** A compound tile's own look, when its person set one (`tileChannels` in its displayConfig); null = drawn as always. */
    val tileLook: com.eumeter.ui.model.TileLook? = null,
)

/** All metric IDs in this panel and recursively in all nested child panels. */
fun PanelWithMetrics.allMetricIds(): Set<Long> =
    metrics.map { it.id }.toSet() + childPanels.flatMap { it.allMetricIds() }

/** All metric IDs across a list of top-level panels, including all nested children. */
fun List<PanelWithMetrics>.allMetricIds(): Set<Long> =
    flatMap { it.allMetricIds() }.toHashSet()
