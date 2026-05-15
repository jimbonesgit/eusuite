package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import javax.inject.Inject

class LogMetricEntryUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
) {
    suspend operator fun invoke(
        metricId: Long,
        valueNumeric: Double? = null,
        valueInt: Long? = null,
        valueBool: Boolean? = null,
        valueText: String? = null,
        note: String? = null,
    ): Long {
        // SURVEY metrics produce SurveyResponse rows, not MetricEntry rows.
        // Guard here to prevent silent data pollution if SURVEY is ever enabled upstream.
        val metric = metricRepository.getMetricById(metricId)
        require(metric?.inputType != Metric.InputType.SURVEY) {
            "LogMetricEntryUseCase must not be called for SURVEY metrics (id=$metricId)"
        }
        val entry = MetricEntry(
            metricId = metricId,
            timestamp = System.currentTimeMillis(),
            valueNumeric = valueNumeric,
            valueInt = valueInt,
            valueBool = valueBool,
            valueText = valueText,
            note = note,
        )
        return metricRepository.insertEntry(entry)
    }
}
