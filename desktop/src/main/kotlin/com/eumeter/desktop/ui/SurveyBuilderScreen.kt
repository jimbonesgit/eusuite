package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.SurveyOps
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyQuestion

/**
 * Building or editing a survey.
 *
 * Editing an existing survey REPLACES its question set (old rows are
 * tombstoned, not deleted) so past responses can still find the question
 * they answered. That is why a survey's questions are safe to reorder or
 * reword without rewriting history: the sitting keeps pointing at the
 * question uid it was actually given.
 */
@Composable
fun SurveyBuilderScreen(
    store: DesktopStore,
    existing: Survey?,
    onDone: () -> Unit,
) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var description by remember(existing?.id) { mutableStateOf(existing?.description.orEmpty()) }
    var questions by remember(existing?.id) {
        mutableStateOf(existing?.questions ?: emptyList())
    }
    var addMenu by remember { mutableStateOf(false) }

    fun replace(index: Int, q: SurveyQuestion) {
        questions = questions.toMutableList().also { it[index] = q }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDone, modifier = Modifier.handCursor()) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); EuLabel("Surveys") }
            Spacer(Modifier.width(8.dp))
            Text(
                if (existing == null) "New survey" else "Edit survey",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(12.dp))

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            com.eumeter.look.EuOutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            com.eumeter.look.EuOutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )

            questions.forEachIndexed { index, question ->
                QuestionEditor(
                    index = index,
                    question = question,
                    canMoveUp = index > 0,
                    canMoveDown = index < questions.lastIndex,
                    onChange = { replace(index, it) },
                    onRemove = {
                        questions = questions.filterIndexed { i, _ -> i != index }
                    },
                    onMove = { delta ->
                        val to = index + delta
                        if (to in questions.indices) {
                            questions = questions.toMutableList().also {
                                it.add(to, it.removeAt(index))
                            }
                        }
                    },
                )
            }

            Box {
                FilledTonalButton(onClick = { addMenu = true }, modifier = Modifier.handCursor()) {
                    EuLabel("Add question")
                }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    SurveyQuestion.Type.entries.forEach { type ->
                        com.eumeter.look.EuMenuItem(
                            text = { EuLabel(type.displayName) },
                            onClick = {
                                addMenu = false
                                questions = questions + SurveyQuestion(
                                    // Ids are assigned by the store on save. Until
                                    // then a NEGATIVE placeholder keeps each new
                                    // question distinct in this list without ever
                                    // colliding with a real row id.
                                    id = -(questions.size + 1).toLong(),
                                    prompt = "",
                                    type = type,
                                    options = if (type == SurveyQuestion.Type.MULTIPLE_CHOICE)
                                        listOf("", "") else emptyList(),
                                )
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        val problem = when {
            title.isBlank() -> "Give the survey a title."
            questions.isEmpty() -> "Add at least one question."
            questions.any { it.prompt.isBlank() } -> "Every question needs a prompt."
            questions.any {
                it.type == SurveyQuestion.Type.MULTIPLE_CHOICE &&
                    it.options.count { o -> o.isNotBlank() } < 2
            } -> "Multiple-choice questions need at least two options."
            else -> null
        }
        if (problem != null) {
            Text(problem, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                enabled = problem == null,
                onClick = {
                    // Blank options are scaffolding from the editor, not choices.
                    val cleaned = questions.map { q ->
                        q.copy(options = q.options.filter { it.isNotBlank() })
                    }
                    if (existing == null) {
                        SurveyOps.createSurvey(store, title, description.ifBlank { null }, cleaned)
                    } else {
                        SurveyAdapter(store).rowOf(existing)?.let { row ->
                            SurveyOps.updateSurvey(
                                store, row, title, description.ifBlank { null }, cleaned,
                            )
                        }
                    }
                    onDone()
                },
                modifier = Modifier.handCursor(),
            ) { EuLabel("Save") }
            TextButton(onClick = onDone, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
        }
    }
}

@Composable
private fun QuestionEditor(
    index: Int,
    question: SurveyQuestion,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onChange: (SurveyQuestion) -> Unit,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1}. ${question.type.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { onMove(-1) }, enabled = canMoveUp,
                    modifier = Modifier.handCursor(),
                ) { Icon(Icons.Outlined.ArrowUpward, contentDescription = "Move up") }
                IconButton(
                    onClick = { onMove(1) }, enabled = canMoveDown,
                    modifier = Modifier.handCursor(),
                ) { Icon(Icons.Outlined.ArrowDownward, contentDescription = "Move down") }
                IconButton(onClick = onRemove, modifier = Modifier.handCursor()) {
                    Icon(Icons.Outlined.Close, contentDescription = "Remove question")
                }
            }
            Spacer(Modifier.height(8.dp))

            com.eumeter.look.EuOutlinedTextField(
                value = question.prompt,
                onValueChange = { onChange(question.copy(prompt = it)) },
                label = { Text("Prompt") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = question.isRequired,
                    onCheckedChange = { onChange(question.copy(isRequired = it)) },
                    modifier = Modifier.handCursor(),
                )
                Text("Required", style = MaterialTheme.typography.bodySmall)
            }

            when (question.type) {
                SurveyQuestion.Type.LIKERT -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.eumeter.look.EuOutlinedTextField(
                            value = question.scaleMin.toString(),
                            onValueChange = { v ->
                                v.trim().toIntOrNull()?.let { onChange(question.copy(scaleMin = it)) }
                            },
                            label = { Text("From") },
                            singleLine = true,
                            modifier = Modifier.width(110.dp),
                        )
                        com.eumeter.look.EuOutlinedTextField(
                            value = question.scaleMax.toString(),
                            onValueChange = { v ->
                                v.trim().toIntOrNull()?.let { onChange(question.copy(scaleMax = it)) }
                            },
                            label = { Text("To") },
                            singleLine = true,
                            modifier = Modifier.width(110.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    // Labels are optional, and only meaningful when there is
                    // one per point — a partial set would silently label some
                    // points and not others, so it is all or nothing.
                    val points = (question.scaleMax - question.scaleMin + 1).coerceIn(0, 20)
                    Text(
                        "Point labels (optional, one per line — needs exactly $points)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    com.eumeter.look.EuOutlinedTextField(
                        value = question.pointLabels.joinToString("\n"),
                        onValueChange = { v ->
                            val labels = v.split("\n")
                            onChange(
                                question.copy(
                                    pointLabels = if (labels.all { it.isBlank() }) emptyList() else labels,
                                ),
                            )
                        },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                    Spacer(Modifier.height(6.dp))
                    question.options.forEachIndexed { i, option ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.eumeter.look.EuOutlinedTextField(
                                value = option,
                                onValueChange = { v ->
                                    onChange(
                                        question.copy(
                                            options = question.options.toMutableList()
                                                .also { it[i] = v },
                                        ),
                                    )
                                },
                                label = { Text("Option ${i + 1}") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    onChange(
                                        question.copy(
                                            options = question.options
                                                .filterIndexed { j, _ -> j != i },
                                        ),
                                    )
                                },
                                modifier = Modifier.handCursor(),
                            ) { Icon(Icons.Outlined.Close, contentDescription = "Remove option") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { onChange(question.copy(options = question.options + "")) },
                            modifier = Modifier.handCursor(),
                        ) { EuLabel("Add option") }
                        Spacer(Modifier.width(8.dp))
                        Checkbox(
                            checked = question.allowMultiple,
                            onCheckedChange = { onChange(question.copy(allowMultiple = it)) },
                            modifier = Modifier.handCursor(),
                        )
                        Text("Allow several", style = MaterialTheme.typography.bodySmall)
                    }
                }

                else -> Unit
            }
        }
    }
}
