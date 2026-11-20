package com.eumeter.ui.routine

import com.eumeter.ui.model.PanelInputType
import java.time.LocalDate
import java.time.ZoneId

/**
 * WHAT A RECORD STEP WRITES into the metric it names, in the columns that
 * metric's own taps write: a Yes/No as valueBool, a number as valueInt
 * (Number tiles counting whole units, INTEGER) or valueNumeric, a text
 * (Text Entry, Multiple Choice) as valueText. A step that does not fit its
 * metric's kind writes nothing — never a value in a column the metric does
 * not read.
 *
 * Shared as source by the phone (RoutineEngine) and the desktop
 * (DesktopRoutines), so a routine firing on either writes the same value
 * into the same row (docs/ROUTINES.md §5.2).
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
    fun modesFor(type: PanelInputType): List<RecordMode> = when (type) {
        PanelInputType.BOOLEAN -> listOf(RecordMode.TRUE, RecordMode.FALSE)
        PanelInputType.NUMERIC, PanelInputType.INTEGER -> listOf(RecordMode.ADD, RecordMode.NUMBER)
        PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE -> listOf(RecordMode.TEXT)
        else -> emptyList()
    }

    fun canRecord(type: PanelInputType): Boolean = modesFor(type).isNotEmpty()

    /** What an Ask step can ask for with the metric's own input. */
    val ASKABLE: Set<PanelInputType> = setOf(
        PanelInputType.BOOLEAN, PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.STRING,
        PanelInputType.MULTIPLE_CHOICE, PanelInputType.SURVEY, PanelInputType.NOTE, PanelInputType.TODO,
    )

    fun fmt(d: Double): String = if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()

    /**
     * The value [step] writes into a metric of [type] (its [config]) for a
     * firing at [at] on [date]. [latest] = the metric's last ordinary value
     * (no reset, no summary), asked only for Add on a running value.
     */
    suspend fun valueFor(
        step: RoutineStep.Record, type: PanelInputType, config: String?, routine: Routine,
        at: Long, date: LocalDate, zone: ZoneId,
        latest: suspend () -> Double?,
    ): Value? {
        if (step.mode !in modesFor(type)) return null
        val isInt = type == PanelInputType.INTEGER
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
                    org.json.JSONObject(config ?: "{}").optBoolean("accumulate", isInt)
                }.getOrDefault(isInt)
                val base = if (accumulate) 0.0 else latest() ?: 0.0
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
