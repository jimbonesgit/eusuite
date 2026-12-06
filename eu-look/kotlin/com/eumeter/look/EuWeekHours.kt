package com.eumeter.look

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.TimeZone

/**
 * WHEN THINGS HAPPEN IN A WEEK — seven rows of 24 hours, Monday first, each
 * square fuller the more fell in that hour (eumessages' Mirror first; now
 * one drawing for every app: eumeter's data pages show it for counts —
 * messages arrived, unlocks, any tally). Figures stay the caller's to say;
 * this only draws.
 */
object EuWeekHoursData {
    /**
     * [points] (instant, weight) into [day][hour], Monday = 0. Each point
     * falls on the clock it happened on: [offsetMin] gives its UTC offset in
     * minutes when known, else this device's zone at that instant.
     */
    fun of(points: List<Pair<Long, Double>>, offsetMin: (Int) -> Int? = { null }): Array<DoubleArray> {
        val grid = Array(7) { DoubleArray(24) }
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val zone = TimeZone.getDefault()
        for ((i, p) in points.withIndex()) {
            val (t, w) = p
            val off = offsetMin(i)?.let { it * 60_000L } ?: zone.getOffset(t).toLong()
            utc.timeInMillis = t + off
            val day = (utc.get(Calendar.DAY_OF_WEEK) + 5) % 7
            grid[day][utc.get(Calendar.HOUR_OF_DAY)] += w
        }
        return grid
    }
}

@Composable
fun EuWeekHours(
    grid: Array<DoubleArray>, modifier: Modifier = Modifier,
    /** A tap on a square: its day (Monday = 0) and hour. Null (the default) leaves the drawing as it always was. */
    onHour: ((day: Int, hour: Int) -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val peak = grid.maxOf { row -> row.max() }.takeIf { it > 0 } ?: 1.0
    val accent = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Column(modifier.fillMaxWidth()) {
        for ((d, name) in listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").withIndex()) Row(
            Modifier.fillMaxWidth().padding(vertical = 1.5.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, Modifier.width(38.dp), style = MaterialTheme.typography.labelMedium, color = muted)
            Canvas(Modifier.weight(1f).height(16.dp).then(
                if (onHour == null) Modifier else Modifier.pointerInput(d, onHour) {
                    detectTapGestures { at -> onHour(d, (at.x / (size.width / 24f)).toInt().coerceIn(0, 23)) }
                })) {
                val w = size.width / 24f
                for (h in 0 until 24) {
                    val n = grid[d][h]
                    drawRoundRect(
                        if (n <= 0.0) empty else accent.copy(alpha = (0.25f + 0.75f * (n / peak)).toFloat().coerceIn(0f, 1f)),
                        topLeft = Offset(h * w + 1f, 0f), size = Size(w - 2f, size.height), cornerRadius = CornerRadius(4f),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 38.dp, top = 2.dp)) {
            for (h in listOf("0", "6", "12", "18")) Text(h, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}
