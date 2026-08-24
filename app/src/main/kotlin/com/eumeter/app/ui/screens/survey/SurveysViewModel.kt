package com.eumeter.app.ui.screens.survey

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.SurveyCodec
import com.eumeter.app.domain.model.Survey
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.usecase.EnsureSurveyMetricUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SurveysViewModel @Inject constructor(
    private val surveyRepository: SurveyRepository,
    private val metricRepository: MetricRepository,
    private val ensureSurveyMetric: EnsureSurveyMetricUseCase,
) : ViewModel() {

    val surveys: StateFlow<List<Survey>> = surveyRepository.observeActiveSurveys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    /**
     * Decodes a pasted portable survey string and saves it — including the
     * survey's metric + home panel, like any metric creation. Calls
     * [onImported] with the new survey id.
     */
    fun importSurvey(text: String, onImported: (Long) -> Unit) {
        val survey = SurveyCodec.decode(text)
        if (survey == null) {
            _importError.value = "That doesn't look like a valid survey code."
            return
        }
        viewModelScope.launch {
            val surveyId = surveyRepository.saveSurvey(survey)
            ensureSurveyMetric(surveyId, survey.title)
            onImported(surveyId)
        }
    }

    fun clearImportError() { _importError.value = null }

    /** Full portable definition (questions included) for sharing as a file. */
    fun exportSurveyText(id: Long, onText: (String?) -> Unit) {
        viewModelScope.launch {
            onText(surveyRepository.getSurvey(id)?.let { SurveyCodec.encode(it) })
        }
    }

    /** Deletes the survey together with its metric (a survey IS a metric). */
    fun deleteSurvey(id: Long) {
        viewModelScope.launch {
            metricRepository.getMetricBySurveyId(id)?.let { metricRepository.deleteMetric(it.id) }
            surveyRepository.deleteSurvey(id)
        }
    }
}
