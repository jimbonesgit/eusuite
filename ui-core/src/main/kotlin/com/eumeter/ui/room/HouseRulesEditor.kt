package com.eumeter.ui.room

import androidx.compose.foundation.layout.Column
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
        EuSwitchRow(
            label = "Notifications only in the bell",
            checked = rules.onlyInBell,
            onChange = { onChange(rules.copy(onlyInBell = it)) },
            about = if (rules.onlyInBell)
                "During $span nothing pops up or makes a sound: each notification is kept in eumeter's bell up top and the phone is kept quiet, until $spanEnd — then one notification tells you what came meanwhile. Calls and alarms ring as your phone's do-not-disturb allows."
            else "Notifications arrive as usual. On a phone this needs euhome with notification access; only the room's name is told to it.",
        )
        if (usesSessions) EuSwitchRow(
            label = "Show what the phone did",
            checked = rules.sessionWindow,
            onChange = { onChange(rules.copy(sessionWindow = it)) },
            about = "A session of this room shows screen time, unlocks, apps used and messages that arrived while it ran, read from euhome and eumessages when you open it. Nothing of it is stored in the room.",
        )
    }
}
