package com.eumeter.ui.time

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuSwitch
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.firstAlarmTime

/** The platform's ring-sound row: the setting, a pick, and the ✕ (back to random, row back into More). */
typealias RingSoundSlot = @Composable (sound: String, onPick: (String) -> Unit, onClear: () -> Unit) -> Unit

/**
 * The ring-sound row a host provides for the fields below when it doesn't
 * pass one (eutime provides the phone's picker at its root). None = the
 * sound isn't offered (a desktop: the library lives on the phone that rings).
 */
val LocalRingSoundRow = staticCompositionLocalOf<RingSoundSlot?> { null }

/** eumeter's words under an alarm's fields: how the tile on its home behaves. */
const val ALARM_FORM_FOOTER_EUMETER =
    "Rings the next time the clock reads this. On home: tap to arm or switch off, hold to change the time."

/**
 * THE ALARM'S FIELDS — the QUICK ALARM (Jim, 2026-09-23, 10-02): an
 * optional name, the time with its repeat, and snooze in view; message and
 * ring sound behind the time's "More", each with a ✕ that clears it and puts
 * it back there.
 *
 * ONE EDITOR FOR ONE ALARM (Jim, 2026-11-20: alarms "are shared and the
 * same"): eumeter's metric editor and eutime's editor both draw THIS, so the
 * same alarm has the same words, the same options in the same order in
 * either app. Moved here unchanged from eumeter's ManageScreen
 * (AlarmTypeFields); the host binds its own state and lends the platform's
 * [soundRow] (the phone's ringtone picker, ui-core/src/phone RingSoundRow).
 * [footer] is the host's line under the fields.
 */
@Composable
fun AlarmFormFields(
    name     : String,
    onName   : (String) -> Unit,
    items    : List<AlarmEditItem>,
    onItems  : (List<AlarmEditItem>) -> Unit,
    message  : String,
    onMessage: (String) -> Unit,
    sound    : String,
    onSound  : (String) -> Unit,
    snooze   : String,
    onSnooze : (String) -> Unit,
    soundRow : RingSoundSlot? = LocalRingSoundRow.current,
    footer   : String = ALARM_FORM_FOOTER_EUMETER,
) {
    // NAME AND SNOOZE ARE IN VIEW (Jim, 2026-10-02: a hidden name read
    // as "names aren't possible", and snooze is not a rarity). The message
    // and the sound come from More, and each carries a ✕ that clears it and
    // puts it back there — nothing More opens is out of reach afterwards.
    var revealed by remember {
        mutableStateOf(buildSet {
            if (message.isNotBlank()) add("message")
            if (sound.isNotBlank()) add("sound")
        })
    }
    val more = listOf("message" to "Message on ring", "sound" to "Ring sound")
        .filter { it.first !in revealed && (it.first != "sound" || soundRow != null) }
        .map { (key, label) -> label to { revealed = revealed + key } }
    // The automatic name is not a name the person gave: the field shows it empty.
    val autoNamed = name.isBlank() || isAutoAlarmNameFor(name, firstAlarmTime(items))
    Spacer(Modifier.height(4.dp))
    com.eumeter.look.EuOutlinedTextField(
        value         = if (autoNamed) "" else name,
        onValueChange = onName,
        label         = { Text("Name (optional)") },
        placeholder   = { Text("The time names it otherwise") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    AlarmTimesFields(
        items  = items,
        update = onItems,
        extras = more,
    )

    if ("message" in revealed) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            com.eumeter.look.EuOutlinedTextField(
                value         = message,
                onValueChange = onMessage,
                label         = { Text("Message on ring") },
                singleLine    = true,
                modifier      = Modifier.weight(1f),
            )
            IconButton(onClick = { revealed = revealed - "message"; onMessage("") }) {
                Icon(Icons.Outlined.Close, contentDescription = "No message")
            }
        }
    }

    // ── Ring sound: system alarm-sound library + custom file ────────────────
    if ("sound" in revealed && soundRow != null) soundRow(
        sound,
        onSound,
        { revealed = revealed - "sound"; onSound("") },
    )

    // ── Snooze: its own switch; the minutes are typed freely ─────────────
    // The switch used to BE "is the field non-blank", so clearing the
    // default 10 to type your own switched snooze off and hid the field
    // (Jim: "buggy"). The switch is its own state now; the field can be
    // emptied and retyped, and only what is there at save counts.
    run {
        var snoozeOn by remember { mutableStateOf(snooze.isNotBlank()) }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier          = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = "Snooze",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            EuSwitch(
                checked         = snoozeOn,
                onCheckedChange = { on ->
                    snoozeOn = on
                    onSnooze(if (on) snooze.ifBlank { "10" } else "")
                },
            )
        }
        if (snoozeOn) {
            com.eumeter.look.EuOutlinedTextField(
                value         = snooze,
                onValueChange = onSnooze,
                label         = { Text("Minutes (comma for several)") },
                isError       = com.eumeter.ui.util.alarmSnoozeProblem(snooze) != null,
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text  = "A ring, its snoozes and the final off (or miss) save as ONE event — snoozes are steps inside it, never separate alarms. Rings sound at alarm volume through silent mode and the lock screen; snoozing never stops the response clock.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text  = footer,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    )
}

/**
 * A TIMER'S FIELDS with its ring sound — the alarm form's shape: an optional
 * name, the length in view, the ring sound behind "More" (only a countdown
 * rings). eumeter's metric editor and eutime's editor both draw this
 * (moved from eumeter's ManageScreen TimerTypeFields, 2026-11-20).
 */
@Composable
fun TimerFormWithSound(
    name    : String,
    onName  : (String) -> Unit,
    mode    : String,
    onMode  : (String) -> Unit,
    length  : String,
    onLength: (String) -> Unit,
    sound   : String,
    onSound : (String) -> Unit,
    soundRow: RingSoundSlot? = LocalRingSoundRow.current,
) {
    val countdown = mode == TIMER_MODE_COUNTDOWN
    var soundShown by remember { mutableStateOf(sound.isNotBlank()) }
    TimerFormFields(
        name     = name,
        onName   = onName,
        mode     = mode,
        onMode   = onMode,
        length   = length,
        onLength = onLength,
        // Only a countdown rings; a stopwatch has no sound to choose.
        extras   = if (countdown && !soundShown && soundRow != null) listOf("Ring sound" to { soundShown = true }) else emptyList(),
    )
    if (countdown && soundShown && soundRow != null) soundRow(
        sound,
        onSound,
        { soundShown = false; onSound("") },
    )
}
