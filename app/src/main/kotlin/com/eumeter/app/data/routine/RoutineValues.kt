package com.eumeter.app.data.routine

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.ui.routine.RecordMode
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.Routines
import java.time.LocalDate
import java.time.ZoneId

/**
 * WHAT A RECORD STEP WRITES into the metric it names, in the columns that
 * metric's own taps write: a Yes/No as valueBool, a number as valueInt
 * (Number tiles counting whole units, INTEGER) or valueNumeric, a text
 * (Text Entry, Multiple Choice) as valueText. A step that does not fit its
 * metric's kind writes nothing — never a value in a column the metric does
 * not read.
 */
object RoutineValues {
    data class Value(
        val numeric: Double? = null,
        val int: Long? = null,
        val bool: Boolean? = null,
        val text: String? = null,
        /** For the routine's Recent list: "Yes", "+1", "evening". */
        val describe: String,
    )

    /** Which modes a metric of [type] can take. */
    fun modesFor(type: Metric.InputType): List<RecordMode> = when (type) {
        Metric.InputType.BOOLEAN -> listOf(RecordMode.TRUE, RecordMode.FALSE)
        Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> listOf(RecordMode.ADD, RecordMode.NUMBER)
        Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE -> listOf(RecordMode.TEXT)
        else -> emptyList()
    }

    fun canRecord(type: Metric.InputType): Boolean = modesFor(type).isNotEmpty()

    private fun fmt(d: Double): String = if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()

    suspend fun valueFor(
        step: RoutineStep.Record, metric: Metric, routine: Routine, at: Long, date: LocalDate, zone: ZoneId,
        latest: suspend () -> MetricEntry?,
    ): Value? {
        if (step.mode !in modesFor(metric.inputType)) return null
        val isInt = metric.inputType == Metric.InputType.INTEGER
        return when (step.mode) {
            RecordMode.TRUE -> Value(bool = true, describe = "Yes")
            RecordMode.FALSE -> Value(bool = false, describe = "No")
            RecordMode.NUMBER -> {
                val n = step.number ?: return null
                if (isInt) Value(int = Math.round(n), describe = Math.round(n).toString())
                else Value(numeric = n, describe = fmt(n))
            }
            RecordMode.ADD -> {
                val n = step.number ?: 1.0
                // As a tile's tap: an accumulating metric's entry IS the
                // increment; a running value gets the last value plus it.
                val accumulate = runCatching {
                    org.json.JSONObject(metric.config ?: "{}").optBoolean("accumulate", isInt)
                }.getOrDefault(isInt)
                val base = if (accumulate) 0.0 else latest()?.takeIf { !it.isReset && !it.isSummary }
                    ?.let { it.valueNumeric ?: it.valueInt?.toDouble() } ?: 0.0
                val v = base + n
                val sign = if (n >= 0) "+" else ""
                if (isInt) Value(int = Math.round(v), describe = sign + fmt(n))
                else Value(numeric = v, describe = sign + fmt(n))
            }
            RecordMode.TEXT -> {
                val t = Routines.recordText(step, routine, at, date, zone) ?: return null
                Value(text = t, describe = t)
            }
        }
    }
}
