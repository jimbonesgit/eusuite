package com.eumeter.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.AudioRecorder
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.capture.HueButton
import com.eumeter.ui.capture.HueWheel
import com.eumeter.ui.capture.NoteButton
import com.eumeter.ui.capture.PulseButton
import com.eumeter.ui.capture.PulseScale
import com.eumeter.ui.theme.ArcLow

/**
 * The capture strip: pulse, hue, word and quick note, always within reach.
 *
 * On the phone these live in a root-level overlay above every screen, so
 * capturing never costs a navigation — that is the whole point of them, and
 * a capture you have to go somewhere to make is a capture you don't make.
 * This is the same idea as a thin persistent strip: it sits below the tab
 * content, so it is present on the log, the metrics list, inside a room —
 * everywhere, exactly as on mobile.
 *
 * The phone's buttons are drag-rich (hold-and-drag the pulse to pick a
 * score, drag the hue button around an arc). Those gestures are built for a
 * thumb; here each button opens a small dialog instead, which is the
 * desktop-shaped way to say the same thing. The DATA is identical — same
 * rows, same fields, same tables — so the phone reads these captures exactly
 * as its own.
 *
 * [store] is the surface being recorded into: inside a room this is that
 * room's store, so a capture made in a room lands in the room's record and
 * nowhere else.
 */
@Composable
fun CaptureBar(store: DesktopStore, roomName: String? = null) {
    var pulseOpen by remember { mutableStateOf(false) }
    var hueOpen by remember { mutableStateOf(false) }
    var wordOpen by remember { mutableStateOf(false) }
    var noteOpen by remember { mutableStateOf(false) }
    var audioOpen by remember { mutableStateOf(false) }
    var noteMenuOpen by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.fillMaxWidth()) {
            // The phone's own button row: note, pulse, hue — three real
            // buttons spaced apart, not a strip of chips. Same components
            // (NoteButton / PulseButton / HueButton), same order, same
            // spacing rule.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NoteButton(
                    hasRecentPulse = false,
                    onTap = { noteMenuOpen = !noteMenuOpen },
                    onDragMenuReveal = { noteMenuOpen = true },
                    onDragReleaseAt = { _, _ -> },
                )
                PulseButton(
                    isActive = false,
                    onButtonPositioned = {},
                    onGestureStart = {},
                    onDrag = {},
                    onGestureEnd = {},
                    onSingleTap = { pulseOpen = true },
                    onDoubleTap = { pulseOpen = true },
                )
                HueButton(
                    isActive = false,
                    onTap = { hueOpen = true },
                    onButtonPositioned = {},
                    onGestureStart = {},
                    onDrag = {},
                    onGestureEnd = {},
                )
            }
            // Where a capture will land is the one thing worth saying here —
            // recording into the wrong surface is unrecoverable by any means
            // the user has.
            Text(
                roomName?.let { "recording into $it" } ?: "recording to your record",
                style = MaterialTheme.typography.labelSmall,
                color = if (roomName != null) AmberGlow
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
            )
        }
    }

    // The note button's radial menu: quick note, word, audio — the phone's
    // three note kinds, in the phone's order.
    if (noteMenuOpen) {
        NoteMenuDialog(
            onQuickNote = { noteMenuOpen = false; noteOpen = true },
            onWord = { noteMenuOpen = false; wordOpen = true },
            onAudio = { noteMenuOpen = false; audioOpen = true },
            onDismiss = { noteMenuOpen = false },
        )
    }

    if (pulseOpen) PulseDialog(store) { pulseOpen = false }
    if (hueOpen) HueDialog(store) { hueOpen = false }
    if (audioOpen) AudioDialog(store) { audioOpen = false }
    if (wordOpen) {
        TextCaptureDialog(
            title = "Word",
            label = "one word",
            confirm = "Catch it",
            onDismiss = { wordOpen = false },
            onSave = { text, tags -> Ops.addWordNote(store, text, tags); wordOpen = false },
        )
    }
    if (noteOpen) {
        TextCaptureDialog(
            title = "Quick note",
            label = "note",
            confirm = "Save",
            multiline = true,
            onDismiss = { noteOpen = false },
            onSave = { text, tags -> Ops.addQuickNote(store, text, tags); noteOpen = false },
        )
    }
}

/** Pulse: a 1–100 score, the same range the phone's arc covers. */
@Composable
private fun PulseDialog(store: DesktopStore, onClose: () -> Unit) {
    var score by remember { mutableStateOf(50) }
    var note by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Pulse") },
        text = {
            Column {
                Text(
                    "$score",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmberGlow,
                )
                Spacer(Modifier.height(6.dp))
                // The phone's own precise-entry control, ported: click
                // anywhere to jump, drag to sweep.
                PulseScale(value = score, onValueChange = { score = it })
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("note (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tags, onValueChange = { tags = it },
                    label = { Text("tags (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                Ops.logPulse(store, score, note.ifBlank { null }, tags.ifBlank { null })
                onClose()
            }) { Text("Log pulse") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/**
 * Hue: feeling as colour.
 *
 * The phone offers a continuous arc under the thumb. A grid of the same
 * hues is the honest desktop equivalent — a cursor can hit a swatch exactly,
 * where a thumb needs a sweep.
 */
@Composable
private fun HueDialog(store: DesktopStore, onClose: () -> Unit) {
    var picked by remember { mutableStateOf<Color?>(null) }
    var tags by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Hue") },
        text = {
            Column {
                // Hue by angle, saturation and value by distance from the
                // centre — the phone's arc mapping, on the full disc a
                // cursor can reach.
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    HueWheel(onPick = { picked = it }, selected = picked)
                }
                Spacer(Modifier.height(8.dp))
                picked?.let { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(c))
                        Spacer(Modifier.width(8.dp))
                        Text("picked", style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = tags, onValueChange = { tags = it },
                    label = { Text("tags (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked != null,
                onClick = {
                    picked?.let { Ops.logHue(store, it.toArgb(), tags.ifBlank { null }) }
                    onClose()
                },
            ) { Text("Log hue") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun TextCaptureDialog(
    title: String,
    label: String,
    confirm: String,
    multiline: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text(label) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = !multiline,
                    minLines = if (multiline) 4 else 1,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tags, onValueChange = { tags = it },
                    label = { Text("tags (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = { onSave(text.trim(), tags.ifBlank { null }) },
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Voice capture.
 *
 * A microphone is not a phone-only device, so audio is a first-class
 * capture here. Recording writes straight into the folder's `audio/`
 * directory and the row references it as `audio/<name>` exactly as
 * BACKUP_SPEC requires, so the phone picks the recording up as its own.
 *
 * A note can be typed while recording, the way it can on the phone — the
 * thought that prompted the recording is usually worth keeping next to it.
 */
@Composable
private fun AudioDialog(store: DesktopStore, onClose: () -> Unit) {
    val recorder = remember { AudioRecorder() }
    val supported = remember { recorder.isSupported() }
    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableStateOf(0L) }
    var savedFile by remember { mutableStateOf<java.io.File?>(null) }
    var savedMs by remember { mutableStateOf(0L) }
    var text by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }

    // Tick while recording so the duration is visibly live.
    androidx.compose.runtime.LaunchedEffect(recording) {
        while (recording) {
            elapsed = recorder.elapsedMs()
            kotlinx.coroutines.delay(200)
        }
    }
    // A dialog dismissed mid-take must not leave the line open.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { if (recorder.isRecording) recorder.stop() }
    }

    fun durationLabel(ms: Long): String {
        val secs = ms / 1000
        return "%d:%02d".format(secs / 60, secs % 60)
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Audio") },
        text = {
            Column {
                if (!supported) {
                    Text(
                        "No microphone available on this machine.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(14.dp).clip(CircleShape)
                                .background(if (recording) ArcLow else OnSurfaceMuted),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                recording -> "recording  ${durationLabel(elapsed)}"
                                savedFile != null -> "recorded  ${durationLabel(savedMs)}"
                                else -> "ready"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = {
                                if (recording) {
                                    savedMs = recorder.stop() ?: 0L
                                    recording = false
                                } else {
                                    val name = "desktop-%d.wav".format(System.currentTimeMillis())
                                    val target = java.io.File(java.io.File(store.folder, "audio"), name)
                                    if (recorder.start(target)) {
                                        savedFile = target
                                        recording = true
                                    }
                                }
                            },
                        ) { Text(if (recording) "Stop" else "Record") }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("note (optional)") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tags, onValueChange = { tags = it },
                    label = { Text("tags (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                // Only offer to save once there is a finished recording —
                // a row pointing at a file still being written would be a
                // reference to nothing.
                enabled = savedFile != null && !recording,
                onClick = {
                    savedFile?.let { f ->
                        Ops.addAudio(store, f.name, savedMs, text.ifBlank { null }, tags.ifBlank { null })
                    }
                    onClose()
                },
            ) { Text("Save recording") }
        },
        dismissButton = {
            TextButton(onClick = {
                if (recorder.isRecording) recorder.stop()
                // Nothing was kept, so don't leave the file behind either.
                if (savedFile != null) runCatching { savedFile?.delete() }
                onClose()
            }) { Text("Cancel") }
        },
    )
}

/**
 * The note button's three kinds: quick note, word, audio.
 *
 * On the phone these fan out radially around the thumb, chosen by dragging
 * toward one. A cursor does not need to be told where its own options are,
 * so they are listed here — same three kinds, same order, same icons.
 */
@Composable
private fun NoteMenuDialog(
    onQuickNote: () -> Unit,
    onWord: () -> Unit,
    onAudio: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Note") },
        text = {
            Column {
                NoteMenuRow(Icons.Outlined.Notes, "Quick note", "Loose thoughts, searchable later", onQuickNote)
                NoteMenuRow(Icons.Outlined.Edit, "Word", "A single word, caught as it came", onWord)
                NoteMenuRow(Icons.Outlined.Mic, "Audio", "A recording, with a note beside it", onAudio)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NoteMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    description: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().handCursor().clickable { onClick() }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = AmberGlow)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
