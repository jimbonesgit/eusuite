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
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface SurveyDao {

    // ── Surveys ─────────────────────────────────────────────────────────────────
    // Survey/question updates carry uid + stamps but record NO sync_history
    // rows: survey_versions is already the definition-change audit trail.

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSurvey(survey: SurveyEntity): Long

    @Update
    suspend fun updateSurveyRaw(survey: SurveyEntity)

    /** THE survey update path — uid carry + stamps + no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun updateSurvey(survey: SurveyEntity) {
        val old = getSurveyById(survey.id) ?: return updateSurveyRaw(survey)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            survey.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        updateSurveyRaw(survey.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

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

    @Query("UPDATE surveys SET isArchived = :archived, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun setArchivedRaw(id: Long, archived: Boolean, stamp: Long, writer: String)

    suspend fun setArchived(id: Long, archived: Boolean) =
        setArchivedRaw(id, archived, SyncStamp.now(), SyncStamp.writerId)

    @Query("UPDATE surveys SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun deleteSurveyRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun deleteSurvey(id: Long, now: Long) =
        deleteSurveyRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    // ── Questions ───────────────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertQuestion(question: QuestionEntity): Long

    @Update
    suspend fun updateQuestionRaw(question: QuestionEntity)

    @Query("SELECT * FROM questions WHERE id = :id")
    suspend fun getQuestionById(id: Long): QuestionEntity?

    /** Question update path — uid carry + stamps (reconcile feeds it fresh-constructed entities). */
    @Transaction
    suspend fun updateQuestion(question: QuestionEntity) {
        val old = getQuestionById(question.id) ?: return updateQuestionRaw(question)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            question.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        updateQuestionRaw(question.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    @Query("SELECT * FROM questions WHERE surveyId = :surveyId AND deletedAt IS NULL ORDER BY sortOrder ASC")
    suspend fun getQuestionsForSurvey(surveyId: Long): List<QuestionEntity>

    /** Also those taken out since: an answer given before keeps its question. */
    @Query("SELECT * FROM questions WHERE surveyId IN (:surveyIds) ORDER BY sortOrder ASC")
    suspend fun questionsEverOf(surveyIds: List<Long>): List<QuestionEntity>

    @Query("SELECT * FROM questions")
    suspend fun getAllQuestions(): List<QuestionEntity>

    /** Soft delete, stamped — a removed question is a tombstone that travels,
     *  never a hard DELETE the merge would undo. Answers stay: history. */
    @Query("UPDATE questions SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE surveyId = :surveyId AND id IN (:ids)")
    suspend fun softDeleteQuestionsRaw(surveyId: Long, ids: List<Long>, now: Long, stamp: Long, writer: String)

    /**
     * Reconciles a survey's question list in one transaction. Existing questions
     * (id != 0) are updated in place so historical answers keep their FK target;
     * removed questions are tombstoned (their answers stay as history); new ones inserted.
     */
    @Transaction
    suspend fun reconcileQuestions(surveyId: Long, questions: List<QuestionEntity>) {
        val keptIds = questions.mapNotNull { it.id.takeIf { id -> id != 0L } }
        val removed = getQuestionsForSurvey(surveyId).map { it.id }.filterNot { it in keptIds }
        if (removed.isNotEmpty()) {
            softDeleteQuestionsRaw(
                surveyId, removed, System.currentTimeMillis(), SyncStamp.now(), SyncStamp.writerId,
            )
        }
        questions.forEach { q ->
            if (q.id == 0L) insertQuestion(q) else updateQuestion(q)
        }
    }

    // ── Responses & answers ─────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertResponse(response: SurveyResponseEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAnswer(answer: AnswerEntity): Long

    // Sync-ingestion raw updates (responses/answers/versions are otherwise
    // insert-only): foreign stamps are applied verbatim, never re-stamped.
    @Update
    suspend fun updateResponseRaw(response: SurveyResponseEntity)

    @Update
    suspend fun updateAnswerRaw(answer: AnswerEntity)

    @Update
    suspend fun updateVersionRaw(version: SurveyVersionEntity)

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

    @Query("SELECT * FROM answers WHERE responseId IN (:responseIds)")
    suspend fun answersOf(responseIds: List<Long>): List<AnswerEntity>

    @Query("SELECT * FROM answers")
    suspend fun getAllAnswers(): List<AnswerEntity>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM answers WHERE updatedAt > :stamp")
    suspend fun answersNewerThan(stamp: Long): List<AnswerEntity>

    @Query("UPDATE survey_responses SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun deleteResponseRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun deleteResponse(id: Long, now: Long) =
        deleteResponseRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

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
