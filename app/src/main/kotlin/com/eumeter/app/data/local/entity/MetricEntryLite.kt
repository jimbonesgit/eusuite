package com.eumeter.app.data.local.entity

/**
 * A metric entry without its writing — the projection the home pipeline
 * observes (MetricEntryDao.observeAllLite). Column names match the table so
 * Room maps the query straight onto it. `valueText` is present for short
 * text/choice values and NULL for notes and to-dos, whose full text is
 * fetched separately for the newest row only.
 */
data class MetricEntryLite(
    val id: Long,
    val metricId: Long,
    val timestamp: Long,
    val valueNumeric: Double?,
    val valueInt: Long?,
    val valueBool: Boolean?,
    val valueText: String?,
    val isSummary: Boolean,
    val isReset: Boolean,
    val isBackfill: Boolean,
    val sessionId: Long?,
)
