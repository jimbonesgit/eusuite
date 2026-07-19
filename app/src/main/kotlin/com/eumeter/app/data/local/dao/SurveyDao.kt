package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity
import com.eumeter.app.data.local.entity.SurveyVersionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SurveyDao {

    // ── Surveys ─────────────────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSurvey(survey: SurveyEntity): Long

    @Update
    suspend fun updateSurvey(survey: SurveyEntity)

    @Query("SELECT * FROM surveys WHERE isArchived = 0 AND deletedAt IS NULL ORDER BY title ASC")
    fun observeActiveSurveys(): Flow<List<SurveyEntity>>

    @Query("SELECT * FROM surveys WHERE deletedAt IS NULL ORDER BY title ASC")
    fun observeAllSurveys(): Flow<List<SurveyEntity>>

    @Query("SELECT * FROM surveys WHERE id = :id")
    suspend fun getSurveyById(id: Long): SurveyEntity?

    @Query("SELECT * FROM surveys WHERE isArchived = 0 AND deletedAt IS NULL ORDER BY title ASC")
    suspend fun getActiveSurveys(): List<SurveyEntity>

    @Query("SELECT * FROM surveys")
    suspend fun getAllSurveys(): List<SurveyEntity>

    @Query("UPDATE surveys SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE surveys SET deletedAt = :now WHERE id = :id")
    suspend fun deleteSurvey(id: Long, now: Long)

    // ── Questions ───────────────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertQuestion(question: QuestionEntity): Long

    @Update
    suspend fun updateQuestion(question: QuestionEntity)

    @Query("SELECT * FROM questions WHERE surveyId = :surveyId ORDER BY sortOrder ASC")
    suspend fun getQuestionsForSurvey(surveyId: Long): List<QuestionEntity>

    @Query("SELECT * FROM questions")
    suspend fun getAllQuestions(): List<QuestionEntity>

    @Query("DELETE FROM questions WHERE surveyId = :surveyId AND id IN (:ids)")
    suspend fun deleteQuestionsByIds(surveyId: Long, ids: List<Long>)

    /**
     * Reconciles a survey's question list in one transaction. Existing questions
     * (id != 0) are updated in place so historical answers keep their FK target;
     * removed questions are deleted (cascading their answers); new ones inserted.
     */
    @Transaction
    suspend fun reconcileQuestions(surveyId: Long, questions: List<QuestionEntity>) {
        val keptIds = questions.mapNotNull { it.id.takeIf { id -> id != 0L } }
        val removed = getQuestionsForSurvey(surveyId).map { it.id }.filterNot { it in keptIds }
        if (removed.isNotEmpty()) deleteQuestionsByIds(surveyId, removed)
        questions.forEach { q ->
            if (q.id == 0L) insertQuestion(q) else updateQuestion(q)
        }
    }

    // ── Responses & answers ─────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertResponse(response: SurveyResponseEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAnswer(answer: AnswerEntity): Long

    @Transaction
    suspend fun insertResponseWithAnswers(
        response: SurveyResponseEntity,
        answers: List<AnswerEntity>,
    ): Long {
        val responseId = insertResponse(response)
        answers.forEach { insertAnswer(it.copy(responseId = responseId)) }
        return responseId
    }

    @Query("SELECT * FROM survey_responses WHERE id = :id")
    suspend fun getResponseById(id: Long): SurveyResponseEntity?

    @Query("SELECT * FROM survey_responses WHERE surveyId = :surveyId AND deletedAt IS NULL ORDER BY completedAt DESC")
    suspend fun getResponsesForSurvey(surveyId: Long): List<SurveyResponseEntity>

    @Query("SELECT * FROM survey_responses")
    suspend fun getAllResponses(): List<SurveyResponseEntity>

    @Query("SELECT * FROM survey_responses WHERE deletedAt IS NULL ORDER BY completedAt DESC")
    fun observeAllResponses(): Flow<List<SurveyResponseEntity>>

    @Query("SELECT * FROM answers WHERE responseId = :responseId")
    suspend fun getAnswersForResponse(responseId: Long): List<AnswerEntity>

    @Query("SELECT * FROM answers")
    suspend fun getAllAnswers(): List<AnswerEntity>

    @Query("UPDATE survey_responses SET deletedAt = :now WHERE id = :id")
    suspend fun deleteResponse(id: Long, now: Long)

    // ── Version history ─────────────────────────────────────────────────────────
    // One row per save that changes survey content (see SurveyVersionEntity).

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVersion(version: SurveyVersionEntity): Long

    @Query("SELECT * FROM survey_versions WHERE surveyId = :surveyId ORDER BY effectiveFrom DESC LIMIT 1")
    suspend fun getLatestVersionForSurvey(surveyId: Long): SurveyVersionEntity?

    @Query("SELECT * FROM survey_versions WHERE surveyId = :surveyId ORDER BY effectiveFrom ASC")
    suspend fun getVersionsForSurvey(surveyId: Long): List<SurveyVersionEntity>

    @Query("SELECT * FROM survey_versions")
    suspend fun getAllVersions(): List<SurveyVersionEntity>
}
