package com.eumeter.app.data.routine

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.routine.RecordMode
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineStep
import java.time.LocalDate
import java.time.ZoneId

/**
 * The phone's edge onto ui-core's [com.eumeter.ui.routine.RoutineValues]
 * (what a Record step writes), which the desktop shares: only the domain
 * types are translated here.
 */
object RoutineValues {
    fun typeOf(type: Metric.InputType): PanelInputType = PanelInputType.valueOf(type.name)

    fun modesFor(type: Metric.InputType): List<RecordMode> = com.eumeter.ui.routine.RoutineValues.modesFor(typeOf(type))

    fun canRecord(type: Metric.InputType): Boolean = modesFor(type).isNotEmpty()

    suspend fun valueFor(
        step: RoutineStep.Record, metric: Metric, routine: Routine, at: Long, date: LocalDate, zone: ZoneId,
        latest: suspend () -> MetricEntry?,
    ): com.eumeter.ui.routine.RoutineValues.Value? = com.eumeter.ui.routine.RoutineValues.valueFor(
        step, typeOf(metric.inputType), metric.config, routine, at, date, zone,
    ) {
        latest()?.takeIf { !it.isReset && !it.isSummary }?.let { it.valueNumeric ?: it.valueInt?.toDouble() }
    }
}
