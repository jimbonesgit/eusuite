package com.eumeter.ui.room

import com.eumeter.ui.room.PreparedStartSurveys.Decision
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A start survey filled in ahead: Start uses it at once when it still
 * answers the room's survey, and asks again (refilled with what still fits)
 * when the survey changed underneath it.
 */
class PreparedStartSurveyTest {

    private val likert = SurveyQuestion(id = 1, prompt = "Mood", type = SurveyQuestion.Type.LIKERT, isRequired = true)
    private val choice = SurveyQuestion(
        id = 2, prompt = "Where", type = SurveyQuestion.Type.MULTIPLE_CHOICE,
        options = listOf("Home", "Gym"),
    )
    private val free = SurveyQuestion(id = 3, prompt = "Notes", type = SurveyQuestion.Type.FREE_RESPONSE)
    private val survey = Survey(id = 7, title = "Before", questions = listOf(likert, choice, free))

    private val answers = listOf(
        SurveyAnswer(questionId = 1, valueNumeric = 4.0),
        SurveyAnswer(questionId = 2, valueText = "Gym"),
        SurveyAnswer(questionId = 3, valueText = "slept well"),
    )
    private val prepared = PreparedStartSurvey("id:7", answeredAt = 1_000L, answers = answers)

    @Test fun roundTrips() {
        val back = PreparedStartSurveys.decode(PreparedStartSurveys.encode(prepared))
        assertEquals(prepared, back)
    }

    @Test fun garbageDecodesToNothing() {
        assertNull(PreparedStartSurveys.decode("not json"))
        assertNull(PreparedStartSurveys.decode(null))
    }

    @Test fun preparedAndStillValidStartsAtOnceWithItsOwnTime() {
        val d = PreparedStartSurveys.decide(prepared, "id:7", survey)
        assertEquals(Decision.StartNow(answers, 1_000L), d)
    }

    @Test fun nothingPreparedAsksEmpty() {
        assertEquals(Decision.Ask(emptyList(), null), PreparedStartSurveys.decide(null, "id:7", survey))
    }

    @Test fun anotherSurveyNowAsksEmpty() {
        // The room's start survey was swapped for a different one.
        assertEquals(Decision.Ask(emptyList(), null), PreparedStartSurveys.decide(prepared, "id:8", survey))
    }

    @Test fun newRequiredQuestionAsksRefilled() {
        val added = SurveyQuestion(id = 4, prompt = "Energy", type = SurveyQuestion.Type.NUMERIC, isRequired = true)
        val changed = survey.copy(questions = survey.questions + added)
        val d = PreparedStartSurveys.decide(prepared, "id:7", changed)
        assertEquals(Decision.Ask(answers, 1_000L), d)
    }

    @Test fun answersThatNoLongerFitAreDropped() {
        // Scale shrank below the chosen point; the option was renamed.
        val changed = survey.copy(questions = listOf(
            likert.copy(scaleMax = 3),
            choice.copy(options = listOf("Home", "Gym and pool")),
            free,
        ))
        val d = PreparedStartSurveys.decide(prepared, "id:7", changed)
        assertTrue(d is Decision.Ask)
        assertEquals(listOf(answers[2]), (d as Decision.Ask).initial)
    }

    @Test fun removedQuestionIsDroppedButStartStillGoes() {
        val changed = survey.copy(questions = listOf(likert, free))
        val d = PreparedStartSurveys.decide(prepared, "id:7", changed)
        assertEquals(Decision.StartNow(listOf(answers[0], answers[2]), 1_000L), d)
    }

    @Test fun multiPickReadsBothJoins() {
        val multi = choice.copy(allowMultiple = true)
        assertTrue(PreparedStartSurveys.stillFits(multi, SurveyAnswer(questionId = 2, valueText = "Home|Gym")))
        assertTrue(PreparedStartSurveys.stillFits(multi, SurveyAnswer(questionId = 2, valueText = "Home; Gym")))
        // A single-pick question no longer accepts two.
        assertTrue(!PreparedStartSurveys.stillFits(choice, SurveyAnswer(questionId = 2, valueText = "Home|Gym")))
    }
}
