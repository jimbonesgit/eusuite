package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.SurveyOps
import com.eumeter.ui.survey.AnswerDraft
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.ui.survey.answersFrom
import com.eumeter.ui.survey.isAnsweredBy
import com.eumeter.ui.survey.labelForPoint
import com.eumeter.ui.survey.scalePoints
import com.eumeter.ui.survey.validationMessage

/**
 * Taking a survey.
 *
 * One sitting, one screen: every question visible at once, because a desktop
 * window has the room and paging through prompts one at a time is a phone
 * compromise rather than a design. Whether an answer counts, what it becomes
 * when stored and when submission is blocked are all :ui-core's rules
 * (SurveyTaking.kt) — this screen only draws them and hands the result to
 * the store, so the two platforms cannot disagree about what an answer means.
 */
@Composable
fun SurveyTakeScreen(
    store: DesktopStore,
    survey: Survey,
    onDone: () -> Unit,
) {
    var drafts by remember(survey.id) { mutableStateOf<Map<Long, AnswerDraft>>(emptyMap()) }
    // Only shown after a blocked submit: warning someone about a question
    // they have not reached yet is nagging, not helping.
    var showProblems by remember(survey.id) { mutableStateOf(false) }
    val problem = survey.validationMessage(drafts)

    fun edit(questionId: Long, change: (AnswerDraft) -> AnswerDraft) {
        drafts = drafts + (questionId to change(drafts[questionId] ?: AnswerDraft()))
        showProblems = false
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(survey.title, style = MaterialTheme.typography.titleLarge)
        survey.description?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            survey.questions.forEachIndexed { index, question ->
                QuestionField(
                    index = index,
                    question = question,
                    draft = drafts[question.id] ?: AnswerDraft(),
                    // An unanswered REQUIRED question is only marked once the
                    // person has actually tried to submit.
                    flagged = showProblems && question.isRequired &&
                        !question.isAnsweredBy(drafts[question.id]),
                    onChange = { change -> edit(question.id, change) },
                )
            }
            if (survey.questions.isEmpty()) {
                EmptyHint("This survey has no questions yet.")
            }
        }

        Spacer(Modifier.height(12.dp))
        if (showProblems && problem != null) {
            Text(problem, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = {
                    if (problem != null) { showProblems = true; return@FilledTonalButton }
                    val surveyRow = SurveyAdapter(store).rowOf(survey) ?: return@FilledTonalButton
                    // Answers name their question by uid: a question's numeric
                    // id is local to this record, and an answer that survives a
                    // sync has to say which question it answered portably.
                    val uidOfQuestion = store.rows(com.eumeter.desktop.model.T.QUESTIONS)
                        .filter { it.optString("surveyUid") == surveyRow.optString("uid") }
                        .associate { it.optLong("id") to it.optString("uid") }
                    SurveyOps.submitResponse(
                        store = store,
                        survey = surveyRow,
                        answers = survey.answersFrom(drafts),
                        questionUidOf = uidOfQuestion,
                        metric = SurveyOps.metricForSurvey(store, surveyRow),
                    )
                    onDone()
                },
                enabled = survey.questions.isNotEmpty(),
                modifier = Modifier.handCursor(),
            ) { EuLabel("Submit") }
            TextButton(onClick = onDone, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun QuestionField(
    index: Int,
    question: SurveyQuestion,
    draft: AnswerDraft,
    flagged: Boolean,
    onChange: ((AnswerDraft) -> AnswerDraft) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                "${index + 1}.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(
                question.prompt + if (question.isRequired) " *" else "",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (flagged) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(8.dp))

        when (question.type) {
            SurveyQuestion.Type.LIKERT -> {
                // Every point is a chip: the whole scale is visible and one
                // click away, which is the advantage of having the width.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    question.scalePoints.forEach { point ->
                        FilterChip(
                            selected = draft.scalePoint == point,
                            onClick = { onChange { it.copy(scalePoint = point) } },
                            label = { EuLabel(question.labelForPoint(point)) },
                            modifier = Modifier.handCursor(),
                        )
                    }
                }
            }

            SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                Column {
                    question.options.forEachIndexed { i, option ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (question.allowMultiple) {
                                Checkbox(
                                    checked = i in draft.selected,
                                    onCheckedChange = {
                                        onChange { d ->
                                            d.copy(selected = if (i in d.selected) d.selected - i
                                                              else d.selected + i)
                                        }
                                    },
                                    modifier = Modifier.handCursor(),
                                )
                            } else {
                                RadioButton(
                                    selected = draft.selected == setOf(i),
                                    // Single-select REPLACES rather than adds —
                                    // otherwise picking twice stores both.
                                    onClick = { onChange { d -> d.copy(selected = setOf(i)) } },
                                    modifier = Modifier.handCursor(),
                                )
                            }
                            Text(option, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            SurveyQuestion.Type.FREE_RESPONSE -> com.eumeter.look.EuOutlinedTextField(
                value = draft.text,
                onValueChange = { v -> onChange { it.copy(text = v) } },
                modifier = Modifier.fillMaxWidth().widthIn(max = 620.dp),
                minLines = 2,
            )

            SurveyQuestion.Type.NUMERIC -> com.eumeter.look.EuOutlinedTextField(
                value = draft.numericText,
                onValueChange = { v -> onChange { it.copy(numericText = v) } },
                singleLine = true,
                isError = draft.numericText.isNotBlank() &&
                    draft.numericText.trim().toDoubleOrNull() == null,
                supportingText = { Text("Number") },
                modifier = Modifier.widthIn(max = 220.dp),
            )

            // Date and time are typed rather than picked: on a keyboard that
            // is faster than any picker, and the field states its format.
            SurveyQuestion.Type.DATE -> DateField(draft, onChange)
            SurveyQuestion.Type.TIME -> TimeField(draft, onChange)
        }
    }
}

@Composable
private fun DateField(draft: AnswerDraft, onChange: ((AnswerDraft) -> AnswerDraft) -> Unit) {
    var text by remember { mutableStateOf(draft.dateMillis?.let { isoOf(it) } ?: "") }
    val parsed = parseIsoDateUtc(text)
    com.eumeter.look.EuOutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v
            onChange { it.copy(dateMillis = parseIsoDateUtc(v)) }
        },
        singleLine = true,
        isError = text.isNotBlank() && parsed == null,
        supportingText = { Text("YYYY-MM-DD") },
        modifier = Modifier.widthIn(max = 220.dp),
    )
}

@Composable
private fun TimeField(draft: AnswerDraft, onChange: ((AnswerDraft) -> AnswerDraft) -> Unit) {
    var text by remember {
        mutableStateOf(
            if (draft.timeHour != null && draft.timeMinute != null)
                String.format("%02d:%02d", draft.timeHour, draft.timeMinute) else "",
        )
    }
    val parsed = parseClockTime(text)
    com.eumeter.look.EuOutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v
            val hm = parseClockTime(v)
            onChange { it.copy(timeHour = hm?.first, timeMinute = hm?.second) }
        },
        singleLine = true,
        isError = text.isNotBlank() && parsed == null,
        supportingText = { Text("HH:MM") },
        modifier = Modifier.widthIn(max = 220.dp),
    )
}

/** "HH:MM" on a 24-hour clock, or null. */
internal fun parseClockTime(text: String): Pair<Int, Int>? {
    val m = Regex("""^\s*(\d{1,2}):(\d{2})\s*$""").matchEntire(text) ?: return null
    val h = m.groupValues[1].toInt()
    val min = m.groupValues[2].toInt()
    return if (h in 0..23 && min in 0..59) h to min else null
}

/** "YYYY-MM-DD" as UTC-midnight millis — the convention the shared answer
 *  builder expects, and the one date pickers report. */
internal fun parseIsoDateUtc(text: String): Long? {
    if (!Regex("""^\s*\d{4}-\d{2}-\d{2}\s*$""").matches(text)) return null
    return runCatching {
        val d = java.time.LocalDate.parse(text.trim())
        d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrNull()
}

private fun isoOf(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC)
        .toLocalDate().toString()
