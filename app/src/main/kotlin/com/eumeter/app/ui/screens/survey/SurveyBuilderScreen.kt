@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eumeter.app.ui.screens.survey

import com.eumeter.ui.files.EuLabel
import com.eumeter.ui.files.euBarBleed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.eumeter.ui.files.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.ui.survey.SurveyQuestion

/**
 * Basic survey builder: title, description, and an ordered question list.
 * Questions are edited in a dialog; the whole survey saves in one tap.
 * The share icon copies the compact portable survey code to the clipboard.
 */
@Composable
fun SurveyBuilderScreen(
    onBack: () -> Unit,
    viewModel: SurveyBuilderViewModel = hiltViewModel(),
) {
    val title       by viewModel.title.collectAsStateWithLifecycle()
    val description by viewModel.description.collectAsStateWithLifecycle()
    val questions   by viewModel.questions.collectAsStateWithLifecycle()

    val clipboard = LocalClipboardManager.current

    // null = dialog closed, -1 = adding, >= 0 = editing that index.
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        // ── Top bar ──────────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.euBarBleed()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text     = if (title.isBlank()) "New survey" else title,
                style    = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = { clipboard.setText(AnnotatedString(viewModel.exportString())) },
                enabled = viewModel.canSave,
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy survey code")
            }
            FilledTonalButton(
                onClick = { viewModel.save { onBack() } },
                enabled = viewModel.canSave,
            ) { EuLabel("Save") }
        }

        HorizontalDivider(Modifier.euBarBleed(16.dp, 16.dp))
        if (viewModel.isEditing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text     = "Saving updates this survey everywhere it's chosen. " +
                        "Past responses keep the version they answered.",
                    style    = MaterialTheme.typography.labelSmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { viewModel.saveAsCopy { onBack() } },
                    enabled = viewModel.canSave,
                ) { EuLabel("Save as copy") }
            }
        }
        Spacer(Modifier.height(12.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier            = Modifier.weight(1f),
        ) {
            // ── Survey meta ──────────────────────────────────────────────────
            item {
                OutlinedTextField(
                    value         = title,
                    onValueChange = viewModel::setTitle,
                    label         = { Text("Title") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value         = description,
                    onValueChange = viewModel::setDescription,
                    label         = { Text("Description (optional)") },
                    minLines      = 1,
                    maxLines      = 3,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }

            item { Spacer(Modifier.height(4.dp)) }

            // ── Questions ────────────────────────────────────────────────────
            itemsIndexed(questions) { index, question ->
                QuestionCard(
                    index      = index,
                    count      = questions.size,
                    question   = question,
                    onEdit     = { editingIndex = index },
                    onDelete   = { viewModel.removeQuestion(index) },
                    onMoveUp   = { viewModel.moveQuestion(index, -1) },
                    onMoveDown = { viewModel.moveQuestion(index, +1) },
                )
            }

            item {
                FilledTonalButton(
                    onClick  = { editingIndex = -1 },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    EuLabel("Add question")
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // ── Question editor dialog ────────────────────────────────────────────────
    editingIndex?.let { index ->
        QuestionEditorDialog(
            existing  = questions.getOrNull(index),
            onDismiss = { editingIndex = null },
            onConfirm = { question ->
                viewModel.upsertQuestion(index.takeIf { it >= 0 }, question)
                editingIndex = null
            },
        )
    }
}

// ── Question card ─────────────────────────────────────────────────────────────

@Composable
private fun QuestionCard(
    index: Int,
    count: Int,
    question: SurveyQuestion,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 4.dp)) {
            Text(
                text  = "${index + 1}. ${question.type.displayName}" +
                        if (question.isRequired) " · required" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text     = question.prompt,
                style    = MaterialTheme.typography.bodyLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            question.summaryLine()?.let {
                Text(
                    text     = it,
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onMoveUp, enabled = index > 0) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move up")
                }
                IconButton(onClick = onMoveDown, enabled = index < count - 1) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Move down")
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit question")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete question", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** Short config summary shown under the prompt in the builder list. */
private fun SurveyQuestion.summaryLine(): String? = when (type) {
    SurveyQuestion.Type.LIKERT ->
        if (pointLabels.isNotEmpty()) "$scaleMin–$scaleMax: " + pointLabels.joinToString(" / ")
        else "Scale $scaleMin–$scaleMax"
    SurveyQuestion.Type.MULTIPLE_CHOICE ->
        (if (allowMultiple) "Select any: " else "Select one: ") + options.joinToString(" / ")
    else -> null
}

// ── Question editor dialog ────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionEditorDialog(
    existing: SurveyQuestion?,
    onDismiss: () -> Unit,
    onConfirm: (SurveyQuestion) -> Unit,
) {
    var type       by remember { mutableStateOf(existing?.type ?: SurveyQuestion.Type.LIKERT) }
    var prompt     by remember { mutableStateOf(existing?.prompt.orEmpty()) }
    var isRequired by remember { mutableStateOf(existing?.isRequired ?: false) }

    // Likert config (kept as text so partial input doesn't fight the keyboard).
    var minText    by remember { mutableStateOf((existing?.scaleMin ?: 1).toString()) }
    var maxText    by remember { mutableStateOf((existing?.scaleMax ?: 5).toString()) }
    var labelsText by remember { mutableStateOf(existing?.pointLabels?.joinToString("\n").orEmpty()) }

    // Multiple-choice config.
    var optionsText   by remember { mutableStateOf(existing?.options?.joinToString("\n").orEmpty()) }
    var allowMultiple by remember { mutableStateOf(existing?.allowMultiple ?: false) }

    fun buildQuestion(): SurveyQuestion? {
        if (prompt.isBlank()) return null
        val base = SurveyQuestion(
            id         = existing?.id ?: 0,
            prompt     = prompt.trim(),
            type       = type,
            isRequired = isRequired,
        )
        return when (type) {
            SurveyQuestion.Type.LIKERT -> {
                val min = minText.toIntOrNull() ?: return null
                val max = maxText.toIntOrNull() ?: return null
                if (min >= max) return null
                val labels = labelsText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                if (labels.isNotEmpty() && labels.size != max - min + 1) return null
                base.copy(scaleMin = min, scaleMax = max, pointLabels = labels)
            }
            SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                val options = optionsText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                if (options.size < 2) return null
                base.copy(options = options, allowMultiple = allowMultiple)
            }
            else -> base
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text(if (existing == null) "Add question" else "Edit question") },
        text             = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // Type picker
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SurveyQuestion.Type.entries.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick  = { type = t },
                            label    = { EuLabel(t.displayName) },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value         = prompt,
                    onValueChange = { prompt = it },
                    label         = { Text("Question") },
                    minLines      = 1,
                    maxLines      = 4,
                    modifier      = Modifier.fillMaxWidth(),
                )

                when (type) {
                    SurveyQuestion.Type.LIKERT -> {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value           = minText,
                                onValueChange   = { minText = it },
                                label           = { Text("From") },
                                singleLine      = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier        = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value           = maxText,
                                onValueChange   = { maxText = it },
                                label           = { Text("To") },
                                singleLine      = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier        = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value         = labelsText,
                            onValueChange = { labelsText = it },
                            label         = { Text("Point labels (optional, one per line)") },
                            supportingText = { Text("Needs one label per scale point, e.g. \"Not at all\" … \"Nearly every day\"") },
                            minLines      = 2,
                            maxLines      = 6,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                    }

                    SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value         = optionsText,
                            onValueChange = { optionsText = it },
                            label         = { Text("Options (one per line)") },
                            minLines      = 2,
                            maxLines      = 8,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier          = Modifier.fillMaxWidth().padding(top = 4.dp),
                        ) {
                            Text(
                                text     = "Allow multiple selections",
                                style    = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            EuSwitch(checked = allowMultiple, onCheckedChange = { allowMultiple = it })
                        }
                    }

                    else -> Unit
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier          = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(
                        text     = "Required",
                        style    = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    EuSwitch(checked = isRequired, onCheckedChange = { isRequired = it })
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                enabled = buildQuestion() != null,
                onClick = { buildQuestion()?.let(onConfirm) },
            ) { EuLabel(if (existing == null) "Add" else "Done") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { EuLabel("Cancel") }
        },
    )
}
