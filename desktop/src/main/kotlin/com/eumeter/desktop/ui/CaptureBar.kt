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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import com.eumeter.desktop.store.Ops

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

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CaptureChip("pulse", AmberGlow) { pulseOpen = true }
            CaptureChip("hue", ArcMid) { hueOpen = true }
            CaptureChip("word", GoldBright) { wordOpen = true }
            CaptureChip("note", OnSurfaceMuted) { noteOpen = true }
            Spacer(Modifier.weight(1f))
            Text(
                // Where a capture will land is the one thing worth saying
                // here — recording into the wrong surface is unrecoverable
                // by any means the user has.
                roomName?.let { "recording into $it" } ?: "recording to your record",
                style = MaterialTheme.typography.labelSmall,
                color = if (roomName != null) AmberGlow
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (pulseOpen) PulseDialog(store) { pulseOpen = false }
    if (hueOpen) HueDialog(store) { hueOpen = false }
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

@Composable
private fun CaptureChip(label: String, accent: Color, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.handCursor().clickable { onClick() },
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Pulse: a 1–100 score, the same range the phone's arc covers. */
@Composable
private fun PulseDialog(store: DesktopStore, onClose: () -> Unit) {
    var score by remember { mutableStateOf(50f) }
    var note by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Pulse") },
        text = {
            Column {
                Text(
                    "${score.toInt()}",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmberGlow,
                )
                Slider(
                    value = score,
                    onValueChange = { score = it },
                    valueRange = 1f..100f,
                )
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
                Ops.logPulse(store, score.toInt(), note.ifBlank { null }, tags.ifBlank { null })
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
    // The phone's arc runs hue 270° → 0°; these sample the same sweep.
    val swatches = remember {
        (0..11).map { i -> com.eumeter.ui.capture.hueColor(270f * (1f - i / 11f)) }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Hue") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    swatches.take(6).forEach { c -> Swatch(c, picked == c) { picked = c } }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    swatches.drop(6).forEach { c -> Swatch(c, picked == c) { picked = c } }
                }
                Spacer(Modifier.height(10.dp))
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
private fun Swatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(if (selected) 40.dp else 34.dp)
            .clip(CircleShape)
            .background(color)
            .handCursor()
            .clickable { onClick() },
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
