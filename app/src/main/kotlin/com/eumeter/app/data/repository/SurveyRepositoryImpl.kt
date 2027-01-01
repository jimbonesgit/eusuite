package com.eumeter.app.data.repository

import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity
import com.eumeter.app.data.local.entity.SurveyVersionEntity
import com.eumeter.ui.survey.SurveyCodec
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.ui.survey.SurveyResponse
import com.eumeter.app.domain.repository.SurveyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SurveyRepositoryImpl @Inject constructor(
    private val surveyDao: SurveyDao,
) : SurveyRepository {

    override fun observeActiveSurveys(): Flow<List<Survey>> =
        surveyDao.observeActiveSurveys().map { list -> list.map { it.toDomain() } }

    override fun observeAllSurveys(): Flow<List<Survey>> =
        surveyDao.observeAllSurveys().map { list -> list.map { it.toDomain() } }

    override fun observeAllResponses(): Flow<List<SurveyResponse>> =
        surveyDao.observeAllResponses().map { list ->
            list.map {
                SurveyResponse(
                    id          = it.id,
                    surveyId    = it.surveyId,
                    metricId    = it.metricId,
                    completedAt = it.completedAt,
                )
            }
        }

    override suspend fun getSurvey(id: Long): Survey? {
        val entity = surveyDao.getSurveyById(id) ?: return null
        val questions = surveyDao.getQuestionsForSurvey(id).map { it.toDomain() }
        return entity.toDomain().copy(questions = questions)
    }

    override suspend fun saveSurvey(survey: Survey): Long {
        val surveyId = if (survey.id == 0L) {
            surveyDao.insertSurvey(survey.toEntity().copy(createdAt = System.currentTimeMillis()))
        } else {
            // Preserve identity fields the domain model doesn't manage: the
            // builder edits CONTENT — it must never unarchive, resurrect, or
            // reset the creation date of an existing survey.
            val existing = surveyDao.getSurveyById(survey.id)
            surveyDao.updateSurvey(survey.toEntity().copy(
                createdAt  = survey.createdAt.takeIf { it > 0L } ?: existing?.createdAt ?: System.currentTimeMillis(),
                isArchived = existing?.isArchived ?: survey.isArchived,
                deletedAt  = existing?.deletedAt,
            ))
            survey.id
        }
        surveyDao.reconcileQuestions(
            surveyId  = surveyId,
            questions = survey.questions.mapIndexed { index, q -> q.toEntity(surveyId, index) },
        )
        // Version audit trail: the live rows above are edited in place, so record
        // a full portable snapshot whenever content changed. Future analysis joins
        // survey_responses.completedAt against effectiveFrom to know exactly what
        // definition (wording, scale, options, order) each response was collected
        // under — e.g. to separate conditions across a question rewording.
        val snapshot = SurveyCodec.encode(survey.copy(id = surveyId))
        val latest = surveyDao.getLatestVersionForSurvey(surveyId)
        if (latest?.snapshotJson != snapshot) {
            surveyDao.insertVersion(
                SurveyVersionEntity(
                    surveyId      = surveyId,
                    snapshotJson  = snapshot,
                    effectiveFrom = System.currentTimeMillis(),
                )
            )
        }
        return surveyId
    }

    override suspend fun setArchived(id: Long, archived: Boolean) =
        surveyDao.setArchived(id, archived)

    override suspend fun deleteSurvey(id: Long) =
        surveyDao.deleteSurvey(id, System.currentTimeMillis())

    override suspend fun saveResponse(response: SurveyResponse): Long =
        surveyDao.insertResponseWithAnswers(
            response = SurveyResponseEntity(
                surveyId    = response.surveyId,
                metricId    = response.metricId,
                completedAt = response.completedAt,
            ),
            answers  = response.answers.map {
                AnswerEntity(
                    responseId   = 0,   // filled in by the transaction
                    questionId   = it.questionId,
                    valueNumeric = it.valueNumeric,
                    valueText    = it.valueText,
                )
            },
        )

    override suspend fun getResponse(id: Long): SurveyResponse? {
        val entity = surveyDao.getResponseById(id) ?: return null
        val answers = surveyDao.getAnswersForResponse(id).map {
            SurveyAnswer(
                id           = it.id,
                questionId   = it.questionId,
                valueNumeric = it.valueNumeric,
                valueText    = it.valueText,
            )
        }
        return SurveyResponse(
            id          = entity.id,
            surveyId    = entity.surveyId,
            metricId    = entity.metricId,
            completedAt = entity.completedAt,
            answers     = answers,
        )
    }

    override suspend fun questionsEver(surveyId: Long): List<com.eumeter.ui.survey.SurveySitting.Asked> =
        surveyDao.questionsEverOf(listOf(surveyId)).map { com.eumeter.ui.survey.SurveySitting.Asked(it.toDomain(), it.deletedAt != null) }

    override suspend fun getResponsesForSurvey(surveyId: Long): List<SurveyResponse> =
        surveyDao.getResponsesForSurvey(surveyId).map {
            SurveyResponse(
                id          = it.id,
                surveyId    = it.surveyId,
                metricId    = it.metricId,
                completedAt = it.completedAt,
            )
        }

    // ── Mapping ─────────────────────────────────────────────────────────────────

    private fun SurveyEntity.toDomain() = Survey(
        id          = id,
        title       = title,
        description = description,
        isArchived  = isArchived,
        createdAt   = createdAt,
    )

    private fun Survey.toEntity() = SurveyEntity(
        id          = id,
        title       = title,
        description = description,
        createdAt   = createdAt,
        isArchived  = isArchived,
    )

    private fun QuestionEntity.toDomain(): SurveyQuestion {
        val base = SurveyQuestion(
            id         = id,
            prompt     = prompt,
            type       = SurveyCodec.typeFromTag(type) ?: SurveyQuestion.Type.FREE_RESPONSE,
            isRequired = isRequired,
        )
        return SurveyCodec.applyQuestionConfig(base, config)
    }

    private fun SurveyQuestion.toEntity(surveyId: Long, sortOrder: Int) = QuestionEntity(
        id         = id,
        surveyId   = surveyId,
        prompt     = prompt,
        type       = SurveyCodec.typeTag(type),
        config     = SurveyCodec.encodeQuestionConfig(this),
        sortOrder  = sortOrder,
        isRequired = isRequired,
    )
}
