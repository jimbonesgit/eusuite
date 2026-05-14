package com.eumeter.app.domain.model

data class PanelWithMetrics(
    val panel: Panel,
    val metrics: List<Metric>,
    val latestEntries: Map<Long, MetricEntry?> = emptyMap(),
)
