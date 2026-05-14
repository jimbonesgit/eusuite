package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity

// Survey system is deferred to a future phase. This DAO exists as forward scaffolding only.
@Dao
interface SurveyDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSurvey(survey: SurveyEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertQuestion(question: QuestionEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertResponse(response: SurveyResponseEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAnswer(answer: AnswerEntity): Long

    @Query("SELECT * FROM surveys WHERE isArchived = 0 ORDER BY title ASC")
    suspend fun getActiveSurveys(): List<SurveyEntity>

    @Query("SELECT * FROM questions WHERE surveyId = :surveyId ORDER BY sortOrder ASC")
    suspend fun getQuestionsForSurvey(surveyId: Long): List<QuestionEntity>
}
