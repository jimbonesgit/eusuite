package com.eumeter.app.ui.screens.survey

import com.eumeter.look.euBarBleed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Read-only viewer for one completed survey sitting: prompt + answer, in order. */
@Composable
fun SurveyResponseScreen(
    onBack: () -> Unit,
    viewModel: SurveyResponseViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        // ── Top bar ──────────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.euBarBleed()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text     = state.surveyTitle,
                    style    = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.completedAt > 0) {
                    Text(
                        text  = formatCompletedAt(state.completedAt),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.likertScore?.let {
                Text(
                    // a sum over some of the questions is not the survey's score: it says how many it is over
                    text       = "Score $it" + if (state.likertAnswered < state.likertAsked) " · ${state.likertAnswered} of ${state.likertAsked} answered" else "",
                    style      = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color      = MaterialTheme.colorScheme.primary,
                )
            }
        }

        HorizontalDivider()

        if (state.notFound) {
            Box(
                modifier         = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text  = "This response no longer exists.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier            = Modifier.fillMaxSize().padding(top = 12.dp),
        ) {
            itemsIndexed(state.items) { index, (question, answer) ->
                Column {
                    Text(
                        text  = "${index + 1}. ${question.prompt}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text     = answer?.let { formatAnswer(question, it) } ?: "—",
                        style    = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

private fun formatAnswer(question: SurveyQuestion, answer: SurveyAnswer): String =
    when (question.type) {
        SurveyQuestion.Type.LIKERT -> {
            val point = answer.valueNumeric?.toInt()
            when {
                point == null                    -> "—"
                !answer.valueText.isNullOrBlank() -> "$point — ${answer.valueText}"
                else                             -> "$point"
            }
        }
        SurveyQuestion.Type.NUMERIC -> answer.valueNumeric?.let { v ->
            if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
        } ?: "—"
        else -> answer.valueText?.takeIf { it.isNotBlank() } ?: "—"
    }

private fun formatCompletedAt(millis: Long): String =
    SimpleDateFormat(com.eumeter.look.EuClock.pattern(com.eumeter.common.EuDate.WITH_DAY + " · HH:mm", com.eumeter.common.EuDate.WITH_DAY), Locale.getDefault()).format(Date(millis))
