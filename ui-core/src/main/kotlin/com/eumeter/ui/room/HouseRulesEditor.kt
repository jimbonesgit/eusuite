package com.eumeter.ui.room

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.HouseRules
import com.eumeter.look.EuSwitchRow

/**
 * A ROOM'S HOUSE RULES, edited (Jim, 2026-11-18). One editor for the
 * phone and the desktop: the rules sync with the room, and act on the phone
 * (eumessages) or in eumeter's own session view.
 *
 * Every rule is off in a new room: a room is first of all a separate place
 * ("you could have work in a room and the rest of the phone is personal").
 * Each is chosen for rooms that want it — a conference, a new experience.
 *
 * In force while a session of the room runs (paused counts); in a room
 * without sessions, while the person is in it.
 */
@Composable
fun HouseRulesEditor(
    rules: HouseRules,
    usesSessions: Boolean,
    onChange: (HouseRules) -> Unit,
    modifier: Modifier = Modifier,
    /** The general record's routines (uid → name), in the order they were made: what a session's start or end can call. */
    routines: List<Pair<String, String>> = emptyList(),
) {
    val span = if (usesSessions) "a session" else "you're in this room"
    val spanEnd = if (usesSessions) "the session ends" else "you leave"
    Column(modifier.fillMaxWidth()) {
        Text(
            if (usesSessions) "While a session runs" else "While you're here",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
        EuSwitchRow(
            label = "Hold notifications in the bell",
            checked = rules.onlyInBell,
            onChange = { onChange(rules.copy(onlyInBell = it)) },
            about = if (rules.onlyInBell)
                "During $span nothing pops up or makes a sound: every notification, from any app, is held in eumeter's bell up top and the phone is kept quiet, until $spanEnd. Then one notification tells you what came meanwhile. Ringing calls and alarms are never held: they ring as your phone's do-not-disturb allows."
            else "Notifications arrive as usual. On a phone this needs euhome with notification access; only the room's name is told to it.",
        )
        if (usesSessions) EuSwitchRow(
            label = "Show what the phone did",
            checked = rules.sessionWindow,
            onChange = { onChange(rules.copy(sessionWindow = it)) },
            about = "A session of this room shows screen time, unlocks, apps used and messages that arrived while it ran, read from euhome and eumessages when you open it. Nothing of it is stored in the room.",
        )
        // HIDE THE CLOCK (Jim, 2026-11-22; docs/ROUTINES.md §11.4)
        EuSwitchRow(
            label = "Hide the clock",
            checked = rules.hideClock,
            onChange = { onChange(rules.copy(hideClock = it, hideClockOutside = it && rules.hideClockOutside)) },
            about = if (rules.hideClock)
                "During $span no family app shows the time of day: eumeter, eutime, eumessages, euweather and the others show “–:–” or leave the time out (dates and lengths stay), and on a phone a slim bar of their own (battery, signal) stands in for the status bar. Alarms and timers still ring; a time you are setting still shows in its own field." +
                    (if (rules.hideClockOutside) "" else " Other apps and the lock screen still show the time: those are Android's.") +
                    " “Show the clock” is in the gear on home, and on that bar in every family app."
            else "The time shows as usual.",
        )
        // "…and in other apps (euhome)": each participant's own phone, only where euhome is (ClockHide.outsideHost)
        if (rules.hideClock) com.eumeter.ui.time.ClockHideOutsideRow(rules.hideClockOutside, { onChange(rules.copy(hideClockOutside = it)) })
        // A ROOM CALLS A ROUTINE (docs/ROUTINES.md §11.3): only where there
        // is a routine to call, or one is already named.
        if (usesSessions && (routines.isNotEmpty() || rules.startRoutines.isNotEmpty() || rules.endRoutines.isNotEmpty())) {
            RoutineCall("When a session starts, run", rules.startRoutines, routines) { onChange(rules.withStart(it)) }
            RoutineCall("When a session ends, run", rules.endRoutines, routines) { onChange(rules.withEnd(it)) }
            if (rules.startRoutines.isNotEmpty() || rules.endRoutines.isNotEmpty()) Text(
                "The routine runs as it does anywhere: what it records goes to the general record, not into this room. On a device that doesn't have the routine, nothing runs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

/**
 * What a session's start (or end) runs: the words, and a button naming the
 * routines (or "nothing") that opens the list. Any number may be ticked
 * (Jim, 2026-11-22: a room's session is one more trigger, for any
 * routine); they run in the order they were ticked. The same list a
 * routine's own editor shows as "Also: when a session of … starts".
 */
@Composable
private fun RoutineCall(label: String, chosen: List<String>, routines: List<Pair<String, String>>, onPick: (List<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun nameOf(uid: String) = routines.firstOrNull { it.first == uid }?.second?.ifBlank { "Routine" } ?: "a routine that isn't on this device"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Box(Modifier.weight(1f, fill = false)) {
            TextButton(onClick = { open = true }) { EuLabel(chosen.takeIf { it.isNotEmpty() }?.joinToString(", ") { nameOf(it) } ?: "nothing") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                com.eumeter.look.EuMenuItem(text = { EuLabel("Nothing") }, onClick = { open = false; onPick(emptyList()) })
                // one named that is not on this device stays listed, so it can be seen and taken off
                (routines + chosen.filter { uid -> routines.none { it.first == uid } }.map { it to nameOf(it) }).forEach { (uid, n) ->
                    val on = uid in chosen
                    com.eumeter.look.EuMenuItem(
                        text = { EuLabel(n.ifBlank { "Routine" }) },
                        onClick = { onPick(if (on) chosen - uid else chosen + uid) },
                        trailingIcon = if (on) ({ androidx.compose.material3.Icon(com.eumeter.look.EuIcons.Done, contentDescription = "Chosen") }) else null,
                    )
                }
            }
        }
    }
}
