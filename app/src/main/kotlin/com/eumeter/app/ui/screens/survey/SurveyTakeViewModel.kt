package com.eumeter.app.ui.screens.survey

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Survey
import com.eumeter.app.domain.model.SurveyAnswer
import com.eumeter.app.domain.model.SurveyQuestion
import com.eumeter.app.domain.model.SurveyResponse
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

/** In-progress answer for one question while taking a survey. */
data class AnswerDraft(
    val scalePoint: Int? = null,        // LIKERT
    val text: String = "",              // FREE_RESPONSE
    val numericText: String = "",       // NUMERIC
    val selected: Set<Int> = emptySet(),// MULTIPLE_CHOICE (option indices)
    val dateMillis: Long? = null,       // DATE (UTC midnight from the picker)
    val timeHour: Int? = null,          // TIME
    val timeMinute: Int? = null,
)

@HiltViewModel
class SurveyTakeViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val surveyRepository: SurveyRepository,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
) : ViewModel() {

    val surveyId: Long = checkNotNull(savedStateHandle["surveyId"])

    private val _survey = MutableStateFlow<Survey?>(null)
    val survey: StateFlow<Survey?> = _survey.asStateFlow()

    private val _drafts = MutableStateFlow<Map<Long, AnswerDraft>>(emptyMap())
    val drafts: StateFlow<Map<Long, AnswerDraft>> = _drafts.asStateFlow()

    private val _validationMessage = MutableStateFlow<String?>(null)
    val validationMessage: StateFlow<String?> = _validationMessage.asStateFlow()

    init {
        viewModelScope.launch { _survey.value = surveyRepository.getSurvey(surveyId) }
    }

    fun updateDraft(questionId: Long, transform: (AnswerDraft) -> AnswerDraft) {
        val current = _drafts.value[questionId] ?: AnswerDraft()
        _drafts.value = _drafts.value + (questionId to transform(current))
        _validationMessage.value = null
    }

    fun isAnswered(question: SurveyQuestion): Boolean {
        val draft = _drafts.value[question.id] ?: return false
        return when (question.type) {
            SurveyQuestion.Type.LIKERT          -> draft.scalePoint != null
            SurveyQuestion.Type.MULTIPLE_CHOICE -> draft.selected.isNotEmpty()
            SurveyQuestion.Type.FREE_RESPONSE   -> draft.text.isNotBlank()
            SurveyQuestion.Type.NUMERIC         -> draft.numericText.toDoubleOrNull() != null
            SurveyQuestion.Type.DATE            -> draft.dateMillis != null
            SurveyQuestion.Type.TIME            -> draft.timeHour != null && draft.timeMinute != null
        }
    }

    fun answeredCount(): Int = _survey.value?.questions?.count { isAnswered(it) } ?: 0

    /** Validates required questions, saves the sitting, and reports the response id. */
    fun submit(onSubmitted: (Long) -> Unit) {
        val survey = _survey.value ?: return
        val missing = survey.questions.filter { it.isRequired && !isAnswered(it) }
        if (missing.isNotEmpty()) {
            _validationMessage.value =
                "Please answer the required question" +
                (if (missing.size > 1) "s" else "") + ": " +
                missing.joinToString { "#${survey.questions.indexOf(it) + 1}" }
            return
        }
        val answers = survey.questions.mapNotNull { q ->
            if (isAnswered(q)) buildAnswer(q, _drafts.value.getValue(q.id)) else null
        }
        viewModelScope.launch {
            // A survey IS a metric: every sitting logs a binary "done" entry on
            // the survey's metric (created alongside the survey), powering
            // goals/colours/resets like a yes/no. Hidden from the log timeline —
            // the SurveyResponse row represents the sitting there.
            val metric = metricRepository.getMetricBySurveyId(survey.id)
            val responseId = surveyRepository.saveResponse(
                SurveyResponse(
                    surveyId    = survey.id,
                    metricId    = metric?.id,
                    completedAt = System.currentTimeMillis(),
                    answers     = answers,
                )
            )
            metric?.let { logMetricEntry(it.id, valueBool = true) }
            onSubmitted(responseId)
        }
    }

    private fun buildAnswer(question: SurveyQuestion, draft: AnswerDraft): SurveyAnswer =
        when (question.type) {
            SurveyQuestion.Type.LIKERT -> {
                val point = draft.scalePoint!!
                SurveyAnswer(
                    questionId   = question.id,
                    valueNumeric = point.toDouble(),
                    valueText    = question.pointLabels.getOrNull(point - question.scaleMin),
                )
            }
            SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                val picked = draft.selected.sorted()
                SurveyAnswer(
                    questionId   = question.id,
                    valueNumeric = picked.singleOrNull()?.toDouble(),
                    valueText    = picked.mapNotNull { question.options.getOrNull(it) }
                        .joinToString("; "),
                )
            }
            SurveyQuestion.Type.FREE_RESPONSE -> SurveyAnswer(
                questionId = question.id,
                valueText  = draft.text.trim(),
            )
            SurveyQuestion.Type.NUMERIC -> SurveyAnswer(
                questionId   = question.id,
                valueNumeric = draft.numericText.toDouble(),
            )
            SurveyQuestion.Type.DATE -> SurveyAnswer(
                questionId = question.id,
                valueText  = isoDateFormat.format(Date(draft.dateMillis!!)),
            )
            SurveyQuestion.Type.TIME -> SurveyAnswer(
                questionId = question.id,
                valueText  = String.format(Locale.US, "%02d:%02d", draft.timeHour, draft.timeMinute),
            )
        }

    companion object {
        // The material3 date picker reports UTC-midnight millis, so format in UTC.
        private val isoDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
}
