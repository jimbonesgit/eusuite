package com.eumeter.app.ui.components

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
 * A PANEL DROPPED ON A ROOM'S DOOR — the informed flow (Jim: never
 * accidental, only fully informed). The same dialog, word for word, as the
 * desktop's: two real outcomes under the ownership model, and the one with
 * consequences spells every consequence out before anything moves.
 */
@Composable
fun AddToRoomDialog(
    panelLabel: String,
    metricCount: Int,
    canMove: Boolean,
    roomName: String,
    shared: Boolean,
    onWindow: () -> Unit,
    onMove: () -> Unit,
    onCompound: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmingMove by remember { mutableStateOf(false) }

    if (!confirmingMove) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("“$panelLabel” into “$roomName”") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "A few different things can be meant by this — they " +
                            "differ in where the metric and its history LIVE.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    ChoiceCard(
                        title = "Make a drawer of them",
                        body = "The panels simply join on your home screen — " +
                            "\u201c$panelLabel\u201d and the room door share one panel. " +
                            "Nothing enters the room and nothing changes hands.",
                        onClick = onCompound,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (metricCount > 0) ChoiceCard(
                        title = "A window into the room",
                        body = "A panel with hard-cut corners appears inside the " +
                            "room, and the metric STAYS YOURS: it remains on " +
                            "your home screen, in your personal record, and " +
                            "everything logged through the window records to " +
                            "your general data — " +
                            (if (shared) {
                                "nothing about it becomes visible to the " +
                                    "room's other members."
                            } else {
                                "the room never owns it."
                            }),
                        onClick = onWindow,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (canMove) {
                        ChoiceCard(
                            title = "Move it into the room",
                            body = "The metric moves house: it leaves your home " +
                                "screen and, on the next backup, its entire " +
                                "record moves into the room's own folder." +
                                (if (shared) {
                                    " In a shared room that has real " +
                                        "consequences — the next step spells " +
                                        "them out."
                                } else ""),
                            onClick = { confirmingMove = true },
                        )
                    } else if (metricCount > 0) {
                        Text(
                            "Moving isn't offered for a drawer — a " +
                                "drawer holds several metrics ($metricCount here); " +
                                "move them one panel at a time so each move is " +
                                "its own deliberate act.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
        )
    } else {
        AlertDialog(
            onDismissRequest = { confirmingMove = false },
            title = { Text("Move “$panelLabel” into “$roomName”?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "This is intended and reversible only by moving it " +
                            "back — but it must never happen by accident, so " +
                            "here is everything it does:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Bullet("Its panel leaves your home screen; the metric lives behind this room's door from now on.")
                    Bullet(
                        "On the next backup, the metric AND ALL ITS PAST ENTRIES move out of your " +
                            "personal record and into the room's folder — the room becomes their only home.",
                    )
                    if (shared) {
                        Bullet(
                            "THIS ROOM IS SHARED. Everyone in it syncs its folder, so the metric — " +
                                "including its entire history from before this moment — becomes visible " +
                                "to the room's other members.",
                            emphasis = true,
                        )
                        Bullet("Everything you log to it from now on is likewise theirs to see.")
                    }
                    Bullet("Your personal log, reports and analysis stop including it; the room's own record carries it instead.")
                }
            },
            confirmButton = {
                Button(onClick = onMove) { EuLabel("Move it — I understand") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingMove = false }) { EuLabel("Back") }
            },
        )
    }
}

@Composable
private fun ChoiceCard(title: String, body: String, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Bullet(text: String, emphasis: Boolean = false) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text("•  ", style = MaterialTheme.typography.bodySmall)
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (emphasis) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface,
        )
    }
}
