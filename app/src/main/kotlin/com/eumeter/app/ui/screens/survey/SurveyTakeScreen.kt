@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eumeter.app.ui.screens.survey

import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.ui.survey.SurveyQuestion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Survey entry: all questions in one scrollable column, answered in place,
 * submitted with a single button at the end.
 */
@Composable
fun SurveyTakeScreen(
    onBack: () -> Unit,
    onSubmitted: (responseId: Long) -> Unit,
    viewModel: SurveyTakeViewModel = hiltViewModel(),
) {
    val survey            by viewModel.survey.collectAsStateWithLifecycle()
    val drafts            by viewModel.drafts.collectAsStateWithLifecycle()
    val validationMessage by viewModel.validationMessage.collectAsStateWithLifecycle()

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
                text     = survey?.title ?: "",
                style    = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            survey?.let {
                Text(
                    text  = "${viewModel.answeredCount()}/${it.questions.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider(Modifier.euBarBleed(16.dp, 16.dp))

        val current = survey ?: return

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier            = Modifier.weight(1f).padding(top = 12.dp),
        ) {
            current.description?.takeIf { it.isNotBlank() }?.let { desc ->
                item {
                    Text(
                        text  = desc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            itemsIndexed(current.questions, key = { _, q -> q.id }) { index, question ->
                QuestionBlock(
                    index    = index,
                    question = question,
                    draft    = drafts[question.id] ?: AnswerDraft(),
                    onUpdate = { transform -> viewModel.updateDraft(question.id, transform) },
                )
            }

            item {
                Column {
                    validationMessage?.let {
                        Text(
                            text     = it,
                            style    = MaterialTheme.typography.bodySmall,
                            color    = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    FilledTonalButton(
                        onClick  = { viewModel.submit(onSubmitted) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { EuLabel("Submit") }
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

// ── One question ──────────────────────────────────────────────────────────────

@Composable
private fun QuestionBlock(
    index: Int,
    question: SurveyQuestion,
    draft: AnswerDraft,
    onUpdate: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    Column {
        Text(
            text  = "${index + 1}. ${question.prompt}" + if (question.isRequired) " *" else "",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))

        when (question.type) {
            SurveyQuestion.Type.LIKERT          -> LikertInput(question, draft, onUpdate)
            SurveyQuestion.Type.MULTIPLE_CHOICE -> ChoiceInput(question, draft, onUpdate)
            SurveyQuestion.Type.FREE_RESPONSE   -> FreeResponseInput(draft, onUpdate)
            SurveyQuestion.Type.NUMERIC         -> NumericInput(draft, onUpdate)
            SurveyQuestion.Type.DATE            -> DateInput(draft, onUpdate)
            SurveyQuestion.Type.TIME            -> TimeInput(draft, onUpdate)
        }
    }
}

@Composable
private fun LikertInput(
    question: SurveyQuestion,
    draft: AnswerDraft,
    onUpdate: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    val points = (question.scaleMin..question.scaleMax).toList()
    val labelled = question.pointLabels.size == points.size

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        points.forEachIndexed { i, point ->
            val selected = draft.scalePoint == point
            Surface(
                shape    = RoundedCornerShape(10.dp),
                color    = if (selected) MaterialTheme.colorScheme.secondaryContainer
                           else MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onUpdate { it.copy(scalePoint = point) } },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier          = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    RadioButton(
                        selected = selected,
                        onClick  = { onUpdate { it.copy(scalePoint = point) } },
                    )
                    Text(
                        text  = if (labelled) "$point — ${question.pointLabels[i]}" else "$point",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChoiceInput(
    question: SurveyQuestion,
    draft: AnswerDraft,
    onUpdate: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        question.options.forEachIndexed { i, option ->
            val selected = i in draft.selected
            fun toggle() = onUpdate {
                val newSelection = when {
                    question.allowMultiple && selected -> it.selected - i
                    question.allowMultiple             -> it.selected + i
                    else                               -> setOf(i)
                }
                it.copy(selected = newSelection)
            }
            Surface(
                shape    = RoundedCornerShape(10.dp),
                color    = if (selected) MaterialTheme.colorScheme.secondaryContainer
                           else MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().clickable { toggle() },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier          = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    if (question.allowMultiple) {
                        Checkbox(checked = selected, onCheckedChange = { toggle() })
                    } else {
                        RadioButton(selected = selected, onClick = { toggle() })
                    }
                    Text(text = option, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun FreeResponseInput(
    draft: AnswerDraft,
    onUpdate: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    OutlinedTextField(
        value         = draft.text,
        onValueChange = { new -> onUpdate { it.copy(text = new) } },
        placeholder   = { Text("Your answer…") },
        minLines      = 2,
        maxLines      = 8,
        modifier      = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun NumericInput(
    draft: AnswerDraft,
    onUpdate: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    OutlinedTextField(
        value           = draft.numericText,
        onValueChange   = { new -> onUpdate { it.copy(numericText = new) } },
        placeholder     = { Text("0") },
        singleLine      = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError         = draft.numericText.isNotBlank() && draft.numericText.toDoubleOrNull() == null,
        modifier        = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun DateInput(
    draft: AnswerDraft,
    onUpdate: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }

    OutlinedButton(onClick = { showPicker = true }) {
        Icon(Icons.Outlined.CalendarToday, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        EuLabel(draft.dateMillis?.let { formatUtcDate(it) } ?: "Pick a date")
    }

    if (showPicker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = draft.dateMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton    = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        onUpdate { it.copy(dateMillis = millis) }
                    }
                    showPicker = false
                }) { EuLabel("OK") }
            },
            dismissButton    = {
                TextButton(onClick = { showPicker = false }) { EuLabel("Cancel") }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
private fun TimeInput(
    draft: AnswerDraft,
    onUpdate: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }

    OutlinedButton(onClick = { showPicker = true }) {
        Icon(Icons.Outlined.Schedule, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        EuLabel(
            if (draft.timeHour != null && draft.timeMinute != null)
                String.format(Locale.US, "%02d:%02d", draft.timeHour, draft.timeMinute)
            else "Pick a time"
        )
    }

    if (showPicker) {
        val state = rememberTimePickerState(
            initialHour   = draft.timeHour ?: 12,
            initialMinute = draft.timeMinute ?: 0,
        )
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title            = { Text("Pick a time") },
            text             = { TimePicker(state = state) },
            confirmButton    = {
                TextButton(onClick = {
                    onUpdate { it.copy(timeHour = state.hour, timeMinute = state.minute) }
                    showPicker = false
                }) { EuLabel("OK") }
            },
            dismissButton    = {
                TextButton(onClick = { showPicker = false }) { EuLabel("Cancel") }
            },
        )
    }
}

// The material3 date picker reports UTC-midnight millis, so format in UTC.
private fun formatUtcDate(millis: Long): String =
    SimpleDateFormat(com.eumeter.common.EuDate.WITH_DAY, Locale.getDefault())
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(millis))
