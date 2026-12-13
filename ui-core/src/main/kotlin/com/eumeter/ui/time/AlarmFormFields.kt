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

/** The platform's ring-sound row: the setting, a pick, and the ✕ (back to the default, Random; the row stays in view). */
typealias RingSoundSlot = @Composable (sound: String, onPick: (String) -> Unit, onClear: () -> Unit) -> Unit

/**
 * The ring-sound row a host provides for the fields below when it doesn't
 * pass one (eutime provides the phone's picker at its root). None = the
 * sound isn't offered (a desktop: the library lives on the phone that rings).
 */
val LocalRingSoundRow = staticCompositionLocalOf<RingSoundSlot?> { null }

/**
 * THE ROW IS A TIMER'S (Jim, 2026-12-08: "alarms and timers shouldn't be same sounds?"): a countdown's default is
 * the family's timer beeps, an alarm's a random alarm sound. The timer form says so here, and the phone's picker
 * (ui-core/src/phone RingSoundRow) names and offers the default accordingly.
 */
val LocalRingForTimer = androidx.compose.runtime.compositionLocalOf { false }

/** eumeter's words under an alarm's fields: how the tile on its home behaves. */
const val ALARM_FORM_FOOTER_EUMETER =
    "Rings the next time the clock reads this. On home: tap to arm or switch off, hold to change the time."

/**
 * THE ALARM'S FIELDS — the QUICK ALARM (Jim, 2026-09-23, 10-02): an
 * optional name, the time with its repeat, the ring sound as one quiet row
 * and snooze in view; the message behind the time's "More", with a ✕ that
 * clears it and puts it back there.
 *
 * THE RING SOUND IS IN VIEW (U116, 2026-12-06; it was behind "More"): what
 * an alarm sounds like is not a rarity, and behind "More" it read as "there
 * is one sound". It is the row it always was (the words "Ring sound" and the
 * sound's name, "Random" untouched), so the plain form gains one line and no
 * field. Its ✕ goes back to Random and the row stays. "More" no longer lists
 * it: an entry there could only show a row already on screen.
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
    // comes from More and carries a ✕ that clears it and puts it back there
    // — nothing More opens is out of reach afterwards. The sound is in view.
    var revealed by remember { mutableStateOf(alarmFormRevealed(message)) }
    val more = alarmFormMore(revealed).map { (key, label) -> label to { revealed = revealed + key } }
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
    // In view wherever the host has a picker (a desktop has none: the
    // library lives on the phone that rings).
    if (soundRow != null) soundRow(sound, onSound, { onSound("") })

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

/** What a fresh alarm form shows beyond the plain fields: the message, only when there is one. */
internal fun alarmFormRevealed(message: String): Set<String> =
    if (message.isNotBlank()) setOf("message") else emptySet()

/** What "More" still offers (key to label), in order: all that isn't shown. The ring sound is never here: it is in view. */
internal fun alarmFormMore(revealed: Set<String>): List<Pair<String, String>> =
    listOf("message" to "Message on ring").filter { it.first !in revealed }

/**
 * A TIMER'S FIELDS with its ring sound — the alarm form's shape: an optional
 * name, the length and, for a countdown, the ring sound in view as one quiet
 * row (U116, as the alarm's; only a countdown rings). eumeter's metric editor and eutime's editor both draw this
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
    TimerFormFields(
        name     = name,
        onName   = onName,
        mode     = mode,
        onMode   = onMode,
        length   = length,
        onLength = onLength,
    )
    // Only a countdown rings; a stopwatch has no sound to choose.
    if (countdown && soundRow != null) androidx.compose.runtime.CompositionLocalProvider(LocalRingForTimer provides true) { soundRow(sound, onSound, { onSound("") }) }
}
