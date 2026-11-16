package com.eumeter.ui.time

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A TIMER IN THE METRIC EDITOR — the alarm form's shape (Jim, 2026-11-15:
 * alarms, reminders and timers should be handled alike where they overlap):
 * an optional name the timer supplies itself when left empty, the one thing
 * that matters in view (the length; an alarm's is its time), and the rest
 * behind "More". Same fields on both platforms; what a platform adds to
 * More (the ring sound, chosen on the phone) comes in as [extras], the way
 * the alarm's does.
 *
 * Kept lengths and where runs are logged are NOT here: they are set from
 * the panel's own sheet, where the timer is used.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerFormFields(
    name    : String,
    onName  : (String) -> Unit,
    mode    : String,
    onMode  : (String) -> Unit,
    length  : String,
    onLength: (String) -> Unit,
    extras  : List<Pair<String, () -> Unit>> = emptyList(),
) {
    // The automatic name is not a name the person gave: the field shows it empty.
    val autoNamed = name.isBlank() || isAutoTimerName(name)
    Spacer(Modifier.height(4.dp))
    OutlinedTextField(
        value         = if (autoNamed) "" else name,
        onValueChange = onName,
        label         = { Text("Name (optional)") },
        placeholder   = { Text("\"${timerAutoName(mode)}\" otherwise") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(TIMER_MODE_COUNTDOWN to "Countdown", TIMER_MODE_STOPWATCH to "Stopwatch")
            .forEachIndexed { i, (v, lbl) ->
                SegmentedButton(
                    selected = mode == v,
                    onClick  = { onMode(v) },
                    shape    = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                    label    = { Text(lbl) },
                )
            }
    }
    if (mode == TIMER_MODE_COUNTDOWN) {
        Spacer(Modifier.height(8.dp))
        val secs = parseTimerLength(length)
        OutlinedTextField(
            value          = length,
            onValueChange  = onLength,
            label          = { Text("Length") },
            supportingText = { Text(secs?.let { formatTimerWords(it) } ?: "minutes, or 1:30, 90s, 2h") },
            isError        = length.isNotBlank() && secs == null,
            singleLine     = true,
            modifier       = Modifier.fillMaxWidth(),
        )
    }
    if (extras.isNotEmpty()) {
        var open by remember { mutableStateOf(false) }
        Box {
            TextButton(onClick = { open = true }) { Text("More") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                extras.forEach { (label, reveal) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = { open = false; reveal() })
                }
            }
        }
    }
}

/** What stops a timer's form from saving, or null. A stopwatch has no
 *  length to get wrong. */
fun timerFormProblem(mode: String, length: String): String? =
    if (mode == TIMER_MODE_COUNTDOWN && parseTimerLength(length) == null)
        "Give the countdown a length — minutes, or 1:30, 90s, 2h."
    else null
