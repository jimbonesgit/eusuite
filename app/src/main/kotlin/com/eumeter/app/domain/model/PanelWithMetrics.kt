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
)
