package com.eumeter.app.domain.repository

import com.eumeter.app.domain.model.Survey
import com.eumeter.app.domain.model.SurveyResponse
import kotlinx.coroutines.flow.Flow

interface SurveyRepository {

    fun observeActiveSurveys(): Flow<List<Survey>>

    /** All surveys including archived — used for title lookup in the log. */
    fun observeAllSurveys(): Flow<List<Survey>>

    /** All completed sittings, newest first, without answers loaded. */
    fun observeAllResponses(): Flow<List<SurveyResponse>>

    /** Returns the survey with its full question list, or null if it doesn't exist. */
    suspend fun getSurvey(id: Long): Survey?

    /**
     * Inserts (id == 0) or updates a survey, replacing its question list.
     * Returns the survey id.
     */
    suspend fun saveSurvey(survey: Survey): Long

    suspend fun setArchived(id: Long, archived: Boolean)

    suspend fun deleteSurvey(id: Long)

    /** Saves a completed sitting with its answers. Returns the response id. */
    suspend fun saveResponse(response: SurveyResponse): Long

    /** Returns the response with its answers, or null if it doesn't exist. */
    suspend fun getResponse(id: Long): SurveyResponse?

    /** Responses for a survey, newest first, without answers loaded. */
    suspend fun getResponsesForSurvey(surveyId: Long): List<SurveyResponse>
}
