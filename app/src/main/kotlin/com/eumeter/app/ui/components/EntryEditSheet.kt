package com.eumeter.app.ui.components

import com.eumeter.app.ui.toPanelInputType
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.Delete
import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry

/**
 * The entry editor used outside the Log (metric data views): value, note,
 * tags, and the recorded time — the same editing power the log offers, with
 * the same lock discipline: a locked entry first asks for explicit
 * confirmation before the editor opens. Saves go through the repository's
 * identity-preserving update path (tombstones, session links, recorded
 * offsets all survive).
 */
@Composable
fun EntryEditSheet(
    metric       : Metric,
    entry        : MetricEntry,
    availableTags: List<String>,
    onCreateTag  : (String) -> Unit,
    onSave       : (MetricEntry) -> Unit,
    onDismiss    : () -> Unit,
    /** Registry annotation (the pencil note attachable to any observation)
     *  - rendered when a handler is provided. Edit houses annotate. */
    initialAnnotation: String? = null,
    onSaveAnnotation : ((String) -> Unit)? = null,
    /** Discard-this-observation - chip contexts wire this to Undo. Asked
     *  first, here: an ordinary destructive ask (docs/FAMILY_UI.md §7). */
    onDiscard        : (() -> Unit)? = null,
) {
    var lockConfirmed by remember(entry.id) { mutableStateOf(entry.editLockedAt == null) }

    if (!lockConfirmed) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title            = { Text("Locked entry") },
            text             = {
                Text(
                    "This entry is edit-locked. Edit it anyway? " +
                    "The change is recorded like any other edit.",
                )
            },
            confirmButton    = {
                TextButton(onClick = { lockConfirmed = true }) { EuLabel("Edit anyway") }
            },
            dismissButton    = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
        )
        return
    }

    // Saveable: a turn of the phone kept nothing typed (walkthrough 2026-11-21).
    var valueText by androidx.compose.runtime.saveable.rememberSaveable(entry.id) {
        mutableStateOf(
            // THE FIELD THAT IS SAVED IS THE FIELD THAT IS SHOWN. A reminder's row keeps its words AND the seconds until it
            // was answered: the seconds were shown here and then saved over the words (2026-12-20).
            if (isWordsType(metric.inputType)) entry.valueText.orEmpty()
            else entry.valueNumeric?.toString() ?: entry.valueInt?.toString() ?: entry.valueText ?: "",
        )
    }
    var noteText by androidx.compose.runtime.saveable.rememberSaveable(entry.id) {
        mutableStateOf(com.eumeter.ui.data.saidNote(metric.inputType.toPanelInputType(), entry.note).orEmpty())
    }
    var tags     by androidx.compose.runtime.saveable.rememberSaveable(entry.id) { mutableStateOf(entry.tags) }
    var pendingTimestamp by androidx.compose.runtime.saveable.rememberSaveable(entry.id) { mutableStateOf(entry.timestamp) }
    var annotationText by androidx.compose.runtime.saveable.rememberSaveable(entry.id) { mutableStateOf(initialAnnotation ?: "") }
    var askDiscard by remember(entry.id) { mutableStateOf(false) }

    val isNumeric = metric.inputType == Metric.InputType.NUMERIC
    val isInt     = metric.inputType == Metric.InputType.INTEGER ||
        metric.inputType == Metric.InputType.DURATION || metric.inputType == Metric.InputType.TIMER
    val isBool    = metric.inputType == Metric.InputType.BOOLEAN
    val hasValueField = !isBool && metric.inputType != Metric.InputType.SURVEY &&
        metric.inputType != Metric.InputType.ROOM && metric.inputType != Metric.InputType.SPACER && metric.inputType != Metric.InputType.WIDGET

    fun buildSaved(): MetricEntry? {
        var e = entry.copy(
            note      = if (metric.inputType == Metric.InputType.REMINDER) com.eumeter.ui.reminder.reminderNoteWithText(entry.note, noteText) else noteText.ifBlank { null },
            tags      = tags,
            timestamp = pendingTimestamp,
        )
        if (hasValueField) {
            e = when {
                isNumeric -> {
                    val v = valueText.replace(',', '.').toDoubleOrNull() ?: return null
                    e.copy(valueNumeric = v)
                }
                isInt -> {
                    val v = valueText.toLongOrNull() ?: return null
                    e.copy(valueInt = v)
                }
                else -> e.copy(valueText = valueText.ifBlank { null })
            }
        }
        return e
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text("Edit — ${metric.name}") },
        text             = {
            // The tallest dialog in the app — value, note, tags, the time
            // wheels, annotation — and it was clipped with no scroll on any
            // phone with a handful of tags. Same defect as the room-settings
            // incident, same one-line cure.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hasValueField) {
                    OutlinedTextField(
                        value         = valueText,
                        onValueChange = { valueText = it },
                        label         = { Text(if (isInt && (metric.inputType == Metric.InputType.DURATION || metric.inputType == Metric.InputType.TIMER)) "Value (seconds)" else "Value") },
                        singleLine    = metric.inputType != Metric.InputType.STRING &&
                            !metric.inputType.isNoteLike,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                }
                if (isBool) {
                    val current = entry.valueBool == true
                    // The flip carries the pending TIME too — everything
                    // visible in this dialog saves together, or a time set
                    // moments earlier silently vanished with this shortcut.
                    TextButton(onClick = {
                        onSave(entry.copy(valueBool = !current, timestamp = pendingTimestamp))
                        onDismiss()
                    }) {
                        EuLabel(if (current) "yes → set to no" else "no → set to yes")
                    }
                }
                OutlinedTextField(
                    value         = noteText,
                    onValueChange = { noteText = it },
                    label         = { Text("Note") },
                    singleLine    = false,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                TagPickerSection(
                    currentTags   = tags,
                    availableTags = availableTags,
                    onTagsChanged = { tags = it },
                    onCreateTag   = onCreateTag,
                    startFolded   = true,
                )
                com.eumeter.ui.time.EntryTimeField(
                    timestamp   = pendingTimestamp,
                    tzOffsetMin = entry.tzOffsetMin,
                    onApply     = { pendingTimestamp = it },
                    original    = entry.timestamp,
                    resetKey    = entry.id,
                )
                if (pendingTimestamp != entry.timestamp) {
                    Text(
                        text  = "Time will change when you save.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (onSaveAnnotation != null) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value         = annotationText,
                        onValueChange = { annotationText = it },
                        label         = { Text("Annotation") },
                        singleLine    = false,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                }
                if (onDiscard != null) {
                    TextButton(onClick = { askDiscard = true }) {
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Outlined.Delete, contentDescription = null,
                            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Discard this observation", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton    = {
            TextButton(onClick = {
                buildSaved()?.let {
                    onSave(it)
                    onSaveAnnotation?.invoke(annotationText.trim())
                    onDismiss()
                }
            }) { EuLabel("Save") }
        },
        dismissButton    = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )

    // Discarding asks first, and says what goes. "Keep" returns to the editor
    // with everything typed still there.
    if (askDiscard && onDiscard != null) {
        com.eumeter.look.EuConfirm(
            title       = "Discard this observation?",
            text        = "What was recorded for ${metric.name.ifBlank { "this metric" }} — the value with its note, tags and annotation — is removed from the record. Changes typed here are not saved.",
            confirm     = "Discard",
            dismiss     = "Keep",
            destructive = true,
            onConfirm   = { askDiscard = false; onDiscard(); onDismiss() },
            onDismiss   = { askDiscard = false },
        )
    }
}

/** The types whose editor saves the entry's words ([MetricEntry.valueText]), as `buildSaved` decides it. */
private fun isWordsType(t: Metric.InputType): Boolean = t != Metric.InputType.NUMERIC && t != Metric.InputType.INTEGER &&
    t != Metric.InputType.DURATION && t != Metric.InputType.TIMER && t != Metric.InputType.BOOLEAN
