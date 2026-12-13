package com.eumeter.app.ui.screens.survey

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.app.domain.repository.SurveyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Read-only view of one completed survey sitting. */
data class ResponseUiState(
    val surveyTitle: String = "",
    val completedAt: Long = 0L,
    /** Questions in survey order, paired with their answer (null = skipped). */
    val items: List<Pair<SurveyQuestion, SurveyAnswer?>> = emptyList(),
    /** Sum of Likert answers — the standard total score for instruments like PHQ-9. */
    val likertScore: Int? = null,
    /** The scale questions answered and asked: a score over fewer than all of them says so. */
    val likertAnswered: Int = 0,
    val likertAsked: Int = 0,
    val notFound: Boolean = false,
)

@HiltViewModel
class SurveyResponseViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val surveyRepository: SurveyRepository,
) : ViewModel() {

    val responseId: Long = checkNotNull(savedStateHandle["responseId"])

    private val _uiState = MutableStateFlow(ResponseUiState())
    val uiState: StateFlow<ResponseUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val response = surveyRepository.getResponse(responseId)
            val survey   = response?.let { surveyRepository.getSurvey(it.surveyId) }
            if (response == null || survey == null) {
                _uiState.value = ResponseUiState(notFound = true)
                return@launch
            }
            val answersByQuestion = response.answers.associateBy { it.questionId }
            val items = survey.questions.map { it to answersByQuestion[it.id] }
            val likertAnswers = items
                .filter { (q, a) -> q.type == SurveyQuestion.Type.LIKERT && a?.valueNumeric != null }
                .mapNotNull { (_, a) -> a?.valueNumeric }
            _uiState.value = ResponseUiState(
                surveyTitle = survey.title,
                completedAt = response.completedAt,
                items       = items,
                likertScore = likertAnswers.takeIf { it.isNotEmpty() }?.sum()?.toInt(),
                likertAnswered = likertAnswers.size,
                likertAsked = items.count { (q, _) -> q.type == SurveyQuestion.Type.LIKERT },
            )
        }
    }
}
