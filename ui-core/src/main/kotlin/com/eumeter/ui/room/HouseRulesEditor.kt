package com.eumeter.ui.room

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.HouseRules
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow

/**
 * A ROOM'S HOUSE RULES, edited (Jim, 2026-11-18). One editor for the
 * phone and the desktop: the rules sync with the room, and act on the phone
 * (eumessages, euhome) or in eumeter's own session view.
 *
 * Every rule is off in a new room: a room is first of all a separate place
 * ("you could have work in a room and the rest of the phone is personal").
 * Each is chosen for rooms that want it — a conference, a new experience.
 *
 * In force while a session of the room runs (paused counts); in a room
 * without sessions, while the person is in it.
 */
@Composable
fun HouseRulesEditor(rules: HouseRules, usesSessions: Boolean, onChange: (HouseRules) -> Unit, modifier: Modifier = Modifier) {
    val span = if (usesSessions) "a session" else "you're in this room"
    val spanEnd = if (usesSessions) "the session ends" else "you leave"
    Column(modifier.fillMaxWidth()) {
        Text(
            if (usesSessions) "While a session runs" else "While you're here",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
        Text("Hold notifications", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((h, label) in listOf(HouseRules.Hold.NONE to "Nothing", HouseRules.Hold.MESSAGES to "Messages", HouseRules.Hold.ALL to "Everything")) {
                FilterChip(selected = rules.hold == h, onClick = { onChange(rules.copy(hold = h)) }, label = { EuLabel(label) })
            }
        }
        Text(
            when (rules.hold) {
                HouseRules.Hold.NONE -> "eumessages, where it follows eumeter's rooms, can keep notifications back during $span. Only the room's name is told to it."
                HouseRules.Hold.MESSAGES -> "eumessages keeps messages back during $span. They're in eumeter's bell up top whenever you want to look."
                HouseRules.Hold.ALL -> "eumessages takes every app's notification down as it comes and keeps it for you: eumeter's bell up top shows them all. Android lets each one sound once as it arrives, so turn on Quiet as well to silence that. Calls and alarms always come through."
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        if (rules.hold != HouseRules.Hold.NONE) EuSwitchRow(
            label = "Bring them when $spanEnd",
            checked = rules.bringAtEnd,
            onChange = { onChange(rules.copy(bringAtEnd = it)) },
            about = if (rules.bringAtEnd) "Everything held arrives together then." else "Nothing arrives: they wait under the bell until you look.",
        )
        EuSwitchRow(
            label = "Quiet",
            checked = rules.quiet,
            onChange = { onChange(rules.copy(quiet = it)) },
            about = "euhome, where it follows eumeter's rooms, turns do-not-disturb on during $span and puts back what was there afterwards.",
        )
        if (usesSessions) EuSwitchRow(
            label = "Show what the phone did",
            checked = rules.sessionWindow,
            onChange = { onChange(rules.copy(sessionWindow = it)) },
            about = "A session of this room shows screen time, unlocks, apps used and messages that arrived while it ran, read from euhome and eumessages when you open it. Nothing of it is stored in the room.",
        )
    }
}
