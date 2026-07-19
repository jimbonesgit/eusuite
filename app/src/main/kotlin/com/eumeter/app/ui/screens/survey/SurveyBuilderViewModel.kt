package com.eumeter.app.ui.screens.survey

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.SurveyCodec
import com.eumeter.app.domain.model.Survey
import com.eumeter.app.domain.model.SurveyQuestion
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.usecase.EnsureSurveyMetricUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SurveyBuilderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val surveyRepository: SurveyRepository,
    private val ensureSurveyMetric: EnsureSurveyMetricUseCase,
) : ViewModel() {

    /** -1 = building a new survey. */
    private val initialSurveyId: Long = savedStateHandle["surveyId"] ?: -1L
    private var surveyId: Long = if (initialSurveyId > 0) initialSurveyId else 0L
    private var createdAt: Long = 0L
    private var isArchived: Boolean = false

    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _description = MutableStateFlow("")
    val description: StateFlow<String> = _description.asStateFlow()

    private val _questions = MutableStateFlow<List<SurveyQuestion>>(emptyList())
    val questions: StateFlow<List<SurveyQuestion>> = _questions.asStateFlow()

    init {
        if (initialSurveyId > 0) {
            viewModelScope.launch {
                surveyRepository.getSurvey(initialSurveyId)?.let { survey ->
                    createdAt          = survey.createdAt
                    isArchived         = survey.isArchived
                    _title.value       = survey.title
                    _description.value = survey.description.orEmpty()
                    _questions.value   = survey.questions
                }
            }
        }
    }

    fun setTitle(value: String) { _title.value = value }
    fun setDescription(value: String) { _description.value = value }

    /** Adds ([index] == null) or replaces the question at [index]. */
    fun upsertQuestion(index: Int?, question: SurveyQuestion) {
        _questions.value = _questions.value.toMutableList().also {
            if (index == null) it.add(question) else it[index] = question
        }
    }

    fun removeQuestion(index: Int) {
        _questions.value = _questions.value.toMutableList().also { it.removeAt(index) }
    }

    fun moveQuestion(index: Int, delta: Int) {
        val target = index + delta
        val list = _questions.value.toMutableList()
        if (index !in list.indices || target !in list.indices) return
        list.add(target, list.removeAt(index))
        _questions.value = list
    }

    val canSave: Boolean get() = _title.value.isNotBlank()

    fun save(onSaved: (Long) -> Unit) {
        if (!canSave) return
        viewModelScope.launch {
            surveyId = surveyRepository.saveSurvey(currentSurvey())
            // A survey IS a metric: first save creates its metric + home panel
            // (like every metric type); later saves keep the name in sync.
            ensureSurveyMetric(surveyId, _title.value)
            onSaved(surveyId)
        }
    }

    /** Compact shareable survey code for the current (unsaved) state. */
    fun exportString(): String = SurveyCodec.encode(currentSurvey())

    private fun currentSurvey() = Survey(
        id          = surveyId,
        title       = _title.value.trim(),
        description = _description.value.trim().takeIf { it.isNotBlank() },
        questions   = _questions.value,
        isArchived  = isArchived,
        createdAt   = createdAt,
    )
}
