package com.eumeter.look

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.eumeter.common.HiddenClock

/**
 * THE FAMILY'S RULE FOR SHOWING A TIME OF DAY, as screens read it
 * (docs/FAMILY_UI.md §15; the rule itself is eu-common HiddenClock, and is
 * written there). Reading anything here inside a composable makes it redraw
 * when eumeter hides the clock or shows it again, in every family app.
 *
 * Every place that prints a time of day goes through one of these, never an
 * `if` of its own:
 *  - [time]: a time in a slot of its own → "–:–" while hidden;
 *  - [phrase]: a time inside a line of other words → nothing while hidden;
 *  - [dateTime]: a date with its time → the date alone while hidden;
 *  - [ago]: "5 minutes ago" → gone while hidden (a day or more stays).
 * Dates, durations and counters are not times of day and never come here.
 */
object EuClock {
    private var tick by mutableStateOf(0)

    init { HiddenClock.listeners += { tick++ } }

    /** No time of day is shown right now (Compose state). */
    val hidden: Boolean get() { tick; return HiddenClock.hidden }

    fun time(text: String, instead: String = HiddenClock.DASH): String = if (hidden) instead else text
    fun phrase(text: String): String = if (hidden) "" else text
    fun dateTime(date: String, time: String, sep: String = ", "): String { tick; return HiddenClock.dateTime(date, time, sep) }
    fun pattern(withTime: String, dateOnly: String): String = if (hidden) dateOnly else withTime
    fun ago(text: String, coarse: Boolean = false, instead: String = ""): String { tick; return HiddenClock.ago(text, coarse, instead) }

    /**
     * A FULL DATE as the family writes it ("2026/11/23", eu-common EuDate),
     * with its [time] after it when one is given ("2026/11/23 14:05"); the
     * date alone while the clock is hidden.
     */
    fun fullDate(epochMs: Long, time: String? = null): String {
        tick
        return if (time == null) com.eumeter.common.EuDate.date(epochMs) else com.eumeter.common.EuDate.dateTime(epochMs, time)
    }
}

/**
 * A DESKTOP FAMILY APP'S WAY BACK while the clock is hidden (never a trap):
 * one slim line above the window's content, "Clock hidden" and "Show the
 * clock", there only while eumeter hides the clock. (The phone's is the
 * family's own status bar, eu-look/android EuClockBar.) The desktop's own
 * panel clock is the system's and stays.
 */
@androidx.compose.runtime.Composable
fun EuClockNote(onShow: () -> Unit, content: @androidx.compose.runtime.Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
        if (EuClock.hidden) androidx.compose.foundation.layout.Row(
            androidx.compose.ui.Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Text(
                "Clock hidden",
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = androidx.compose.ui.Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = onShow) { EuLabel("Show the clock") }
        }
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}
