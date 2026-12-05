package com.eumeter.ui.time

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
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
    com.eumeter.look.EuOutlinedTextField(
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
                    label    = { EuLabel(lbl) },
                )
            }
    }
    if (mode == TIMER_MODE_COUNTDOWN) {
        Spacer(Modifier.height(8.dp))
        TimerLengthField(
            value         = length,
            onValueChange = onLength,
            isError       = length.isNotBlank() && parseTimerLength(length) == null,
            modifier      = Modifier.fillMaxWidth(),
        )
    }
    if (extras.isNotEmpty()) {
        var open by remember { mutableStateOf(false) }
        Box {
            TextButton(onClick = { open = true }) { EuLabel("More") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                extras.forEach { (label, reveal) ->
                    com.eumeter.look.EuMenuItem(text = { EuLabel(label) }, onClick = { open = false; reveal() })
                }
            }
        }
    }
}

/**
 * THE LENGTH FIELD, the one both the form and the panel's sheet use.
 *
 * A NUMBER PAD, not the letter keyboard (2026-11-16): a length is digits.
 * The pad types what [parseTimerLength] already reads as minutes ("5",
 * "2.5") — but no phone number pad has a ":" key, and a clock ("1:30") is
 * the form the field itself shows. So while the field has the caret it
 * carries its own ":" key at its end, which types one where the caret is.
 * Nothing about the format changes; a real keyboard (desktop) types
 * everything it always could, units included.
 */
@Composable
fun TimerLengthField(
    value        : String,
    onValueChange: (String) -> Unit,
    modifier     : Modifier = Modifier,
    isError      : Boolean = false,
    textStyle    : TextStyle = LocalTextStyle.current,
) {
    // The caret lives here; the text is the caller's. A text set from
    // outside (a kept length tapped, the form reset) puts the caret at its end.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    var focused by remember { mutableStateOf(false) }
    val secs = parseTimerLength(value)
    com.eumeter.look.EuOutlinedTextField(
        value           = field,
        onValueChange   = { field = it; if (it.text != value) onValueChange(it.text) },
        label           = { Text("Length") },
        supportingText  = { Text(secs?.let { formatTimerWords(it) } ?: "minutes, or 1:30, 90s, 2h") },
        isError         = isError,
        singleLine      = true,
        textStyle       = textStyle,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        trailingIcon    = if (!focused) null else {
            {
                TextButton(
                    onClick  = {
                        val (text, caret) = withColonTyped(field.text, field.selection.min, field.selection.max)
                        field = TextFieldValue(text, TextRange(caret))
                        if (text != value) onValueChange(text)
                    },
                    // The caret stays in the field: this is a key, not a stop.
                    modifier = Modifier.focusProperties { canFocus = false },
                ) { Text(":", style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            }
        },
        modifier        = modifier.onFocusChanged { focused = it.isFocused },
    )
}

/** [text] with a ":" typed over the selection [from]..[to] (a bare caret
 *  when they are equal), and where the caret then stands. */
fun withColonTyped(text: String, from: Int, to: Int): Pair<String, Int> {
    val a = from.coerceIn(0, text.length)
    val b = to.coerceIn(a, text.length)
    return (text.substring(0, a) + ":" + text.substring(b)) to (a + 1)
}

/** What stops a timer's form from saving, or null. A stopwatch has no
 *  length to get wrong. */
fun timerFormProblem(mode: String, length: String): String? =
    if (mode == TIMER_MODE_COUNTDOWN && parseTimerLength(length) == null)
        "Give the countdown a length — minutes, or 1:30, 90s, 2h."
    else null
