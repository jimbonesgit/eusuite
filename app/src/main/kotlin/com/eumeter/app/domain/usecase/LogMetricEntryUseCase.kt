package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import javax.inject.Inject

class LogMetricEntryUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
) {
    // Note on SURVEY metrics: completing a survey logs a binary companion entry
    // (valueBool = true, "survey entered") through here. These entries power
    // goals/colours/resets like any metric but are hidden from the log timeline —
    // the SurveyResponse row represents the sitting there.
    suspend operator fun invoke(
        metricId: Long,
        valueNumeric: Double? = null,
        valueInt: Long? = null,
        valueBool: Boolean? = null,
        valueText: String? = null,
        note: String? = null,
        /** Past timestamp for backfilled entries; null = now. */
        timestamp: Long? = null,
        /** True when entered after the fact (Log → add past entry). */
        isBackfill: Boolean = false,
    ): Long {
        val entry = MetricEntry(
            metricId = metricId,
            timestamp = timestamp ?: System.currentTimeMillis(),
            valueNumeric = valueNumeric,
            valueInt = valueInt,
            valueBool = valueBool,
            valueText = valueText,
            note = note,
            isBackfill = isBackfill,
        )
        return metricRepository.insertEntry(entry)
    }
}
