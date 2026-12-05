package com.eumeter.ui.room

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion

/**
 * The room's START SURVEY, asked inline when a session begins — preliminary
 * data about the new sitting (condition, subject, context…). Each question's
 * own type decides its input: Likert and multiple choice are forced choices,
 * free response is text, numeric is a number. Answers save as a REAL survey
 * response so they analyze with every other sitting of that survey.
 *
 * It can also be FILLED AHEAD (2026-11-19): "Save for later" keeps the
 * answers on this device until Start, which then starts at once with them
 * (see [PreparedStartSurvey]). [initial] refills the form with what was
 * prepared; [preparedAt] says when, and offers "Discard" for it.
 *
 * One sheet for both apps (phone and desktop compile this file), so the
 * two cannot drift apart.
 */
@Composable
fun StartSurveySheet(
    roomName : String,
    survey   : Survey,
    initial  : List<SurveyAnswer> = emptyList(),
    preparedAt: Long? = null,
    onStart  : (List<SurveyAnswer>) -> Unit,
    onSaveForLater: (List<SurveyAnswer>) -> Unit,
    onDiscardPrepared: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val numeric = remember(survey.id, initial) {
        mutableStateMapOf<Long, Double>().apply {
            initial.forEach { a ->
                val q = survey.questions.firstOrNull { it.id == a.questionId } ?: return@forEach
                if ((q.type == SurveyQuestion.Type.LIKERT || q.type == SurveyQuestion.Type.NUMERIC) &&
                    a.valueNumeric != null
                ) put(a.questionId, a.valueNumeric)
            }
        }
    }
    val texts = remember(survey.id, initial) {
        mutableStateMapOf<Long, String>().apply {
            initial.forEach { a ->
                val q = survey.questions.firstOrNull { it.id == a.questionId } ?: return@forEach
                when (q.type) {
                    SurveyQuestion.Type.LIKERT -> Unit
                    SurveyQuestion.Type.NUMERIC -> a.valueNumeric?.let { v ->
                        put(a.questionId, if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString())
                    }
                    SurveyQuestion.Type.MULTIPLE_CHOICE ->
                        put(a.questionId, PreparedStartSurveys.splitChoices(a.valueText).joinToString("|"))
                    else -> a.valueText?.let { put(a.questionId, it) }
                }
            }
        }
    }
    val requiredMet = survey.questions.filter { it.isRequired }.all { q ->
        numeric.containsKey(q.id) || !texts[q.id].isNullOrBlank()
    }
    fun answers(): List<SurveyAnswer> = survey.questions.mapNotNull { q ->
        val num = if (q.type == SurveyQuestion.Type.LIKERT || q.type == SurveyQuestion.Type.NUMERIC)
            numeric[q.id] else null
        val txt = if (num == null) texts[q.id]?.takeIf { it.isNotBlank() } else null
        if (num == null && txt == null) null
        else SurveyAnswer(questionId = q.id, valueNumeric = num, valueText = txt)
    }
    val anyAnswer = numeric.isNotEmpty() || texts.values.any { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text("$roomName — ${survey.title}") },
        text             = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier            = Modifier.verticalScroll(rememberScrollState()),
            ) {
                // Quiet, once: preparing ahead is possible, and what was
                // prepared is what Start will use.
                Text(
                    text  = if (preparedAt != null)
                        "Prepared · ${PreparedStartSurveys.whenLabel(preparedAt)}. Change anything, then start or keep it for later."
                    else
                        "You can fill this in ahead: Save for later keeps it, and Start then uses it.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                survey.questions.forEach { q ->
                    Column {
                        Text(
                            text  = q.prompt + if (q.isRequired) " *" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        when (q.type) {
                            SurveyQuestion.Type.LIKERT -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                ) {
                                    (q.scaleMin..q.scaleMax).forEach { v ->
                                        FilterChip(
                                            selected = numeric[q.id] == v.toDouble(),
                                            onClick  = { numeric[q.id] = v.toDouble() },
                                            label    = { EuLabel(v.toString()) },
                                        )
                                    }
                                }
                                numeric[q.id]?.let { sel ->
                                    q.pointLabels.getOrNull(sel.toInt() - q.scaleMin)?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                ) {
                                    q.options.forEach { opt ->
                                        val selected = texts[q.id]?.split("|")?.contains(opt) == true
                                        FilterChip(
                                            selected = selected,
                                            onClick  = {
                                                texts[q.id] = if (q.allowMultiple) {
                                                    val cur = texts[q.id]?.split("|")?.filter { it.isNotBlank() }.orEmpty()
                                                    (if (selected) cur - opt else cur + opt).joinToString("|")
                                                } else opt
                                            },
                                            label    = { EuLabel(opt) },
                                        )
                                    }
                                }
                            }
                            SurveyQuestion.Type.NUMERIC -> {
                                com.eumeter.look.EuOutlinedTextField(
                                    value         = texts[q.id] ?: "",
                                    onValueChange = { t ->
                                        texts[q.id] = t
                                        t.toDoubleOrNull()?.let { numeric[q.id] = it } ?: numeric.remove(q.id)
                                    },
                                    singleLine = true,
                                    modifier   = Modifier.fillMaxWidth(),
                                )
                            }
                            else -> { // FREE_RESPONSE, DATE, TIME — free text
                                com.eumeter.look.EuOutlinedTextField(
                                    value         = texts[q.id] ?: "",
                                    onValueChange = { texts[q.id] = it },
                                    minLines      = 1,
                                    maxLines      = 4,
                                    modifier      = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                // Keeping it is the lesser act beside starting (FAMILY_UI §10).
                TextButton(enabled = anyAnswer, onClick = { onSaveForLater(answers()) }) {
                    EuLabel("Save for later")
                }
                FilledTonalButton(enabled = requiredMet, onClick = { onStart(answers()) }) {
                    EuLabel("Start session")
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { EuLabel("Cancel") }
                if (preparedAt != null) TextButton(onClick = onDiscardPrepared) {
                    Text("Discard", color = MaterialTheme.colorScheme.error, maxLines = 1,
                        softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        },
    )
}
