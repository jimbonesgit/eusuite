package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun PostPulseChip(
    score: Int,
    graceWindowMs: Long,
    onNoteSubmit: (String) -> Unit,
    onExpire: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    var timeRemainingMs by remember { mutableLongStateOf(graceWindowMs) }

    // Count down the grace window; call onExpire when it closes
    LaunchedEffect(graceWindowMs) {
        val tickMs = 1000L
        while (timeRemainingMs > 0) {
            delay(tickMs)
            timeRemainingMs = (timeRemainingMs - tickMs).coerceAtLeast(0)
        }
        onExpire()
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 4.dp,
        modifier = modifier.padding(horizontal = 24.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row {
                Text(
                    text  = "Pulse $score logged",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Done" else "Add note")
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter   = fadeIn(),
                exit    = fadeOut(),
            ) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value         = noteText,
                        onValueChange = { noteText = it },
                        placeholder   = { Text("Optional note…") },
                        singleLine    = false,
                        maxLines      = 3,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Spacer(Modifier.weight(1f))
                        FilledTonalButton(onClick = { onNoteSubmit(noteText) }) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }
}
