package com.eumeter.app.domain.usecase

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
