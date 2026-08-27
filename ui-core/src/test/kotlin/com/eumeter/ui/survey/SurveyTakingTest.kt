package com.eumeter.ui.survey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules for filling a survey in, now shared by both platforms.
 *
 * These are the survey's meaning rather than any screen's rendering, so they
 * are pinned here: both take screens reach the same answers, and the stored
 * value conventions documented on SurveyAnswer stay true.
 */
class SurveyTakingTest {

    private fun q(
        id: Long,
        type: SurveyQuestion.Type,
        required: Boolean = false,
        min: Int = 1,
        max: Int = 5,
        labels: List<String> = emptyList(),
        options: List<String> = emptyList(),
    ) = SurveyQuestion(
        id = id, prompt = "q$id", type = type, isRequired = required,
        scaleMin = min, scaleMax = max, pointLabels = labels, options = options,
    )

    // ── Answered-ness ───────────────────────────────────────────────────────

    @Test fun `a likert question needs a point`() {
        val question = q(1, SurveyQuestion.Type.LIKERT)
        assertFalse(question.isAnsweredBy(AnswerDraft()))
        assertTrue(question.isAnsweredBy(AnswerDraft(scalePoint = 3)))
    }

    @Test fun `blank and whitespace text is not an answer`() {
        val question = q(1, SurveyQuestion.Type.FREE_RESPONSE)
        assertFalse(question.isAnsweredBy(AnswerDraft(text = "")))
        assertFalse(question.isAnsweredBy(AnswerDraft(text = "   ")))
        assertTrue(question.isAnsweredBy(AnswerDraft(text = "yes")))
    }

    @Test fun `a numeric answer must actually be a number`() {
        val question = q(1, SurveyQuestion.Type.NUMERIC)
        assertFalse(question.isAnsweredBy(AnswerDraft(numericText = "abc")))
        assertFalse(question.isAnsweredBy(AnswerDraft(numericText = "")))
        assertTrue(question.isAnsweredBy(AnswerDraft(numericText = " 7.5 ")))
    }

    @Test fun `a time needs both hour and minute`() {
        val question = q(1, SurveyQuestion.Type.TIME)
        assertFalse(question.isAnsweredBy(AnswerDraft(timeHour = 9)))
        assertTrue(question.isAnsweredBy(AnswerDraft(timeHour = 9, timeMinute = 0)))
    }

    // ── Validation ──────────────────────────────────────────────────────────

    @Test fun `only required questions block submission`() {
        val s = Survey(
            title = "s",
            questions = listOf(
                q(1, SurveyQuestion.Type.FREE_RESPONSE, required = true),
                q(2, SurveyQuestion.Type.FREE_RESPONSE),
            ),
        )
        assertEquals(listOf(1L), s.missingRequired(emptyMap()).map { it.id })
        // Optional left blank — submission is fine.
        val filled = mapOf(1L to AnswerDraft(text = "here"))
        assertTrue(s.missingRequired(filled).isEmpty())
        assertNull(s.validationMessage(filled))
    }

    @Test fun `the validation message names the questions by position`() {
        val s = Survey(
            title = "s",
            questions = listOf(
                q(1, SurveyQuestion.Type.FREE_RESPONSE, required = true),
                q(2, SurveyQuestion.Type.FREE_RESPONSE),
                q(3, SurveyQuestion.Type.NUMERIC, required = true),
            ),
        )
        val msg = s.validationMessage(emptyMap())!!
        assertTrue(msg.contains("#1"))
        assertTrue(msg.contains("#3"))
        assertFalse("the optional question is not demanded", msg.contains("#2"))
        assertTrue("plural when more than one", msg.contains("questions"))
    }

    // ── Answers ─────────────────────────────────────────────────────────────

    @Test fun `only answered questions produce answers`() {
        val s = Survey(
            title = "s",
            questions = listOf(
                q(1, SurveyQuestion.Type.FREE_RESPONSE),
                q(2, SurveyQuestion.Type.FREE_RESPONSE),
            ),
        )
        val answers = s.answersFrom(mapOf(1L to AnswerDraft(text = "said")))
        assertEquals(1, answers.size)
        assertEquals(1L, answers.single().questionId)
    }

    @Test fun `a likert answer stores its point and the label of that point`() {
        val question = q(1, SurveyQuestion.Type.LIKERT, min = 0, max = 3,
            labels = listOf("Not at all", "Several days", "More than half", "Nearly every day"))
        val a = question.toAnswer(AnswerDraft(scalePoint = 2))
        assertEquals(2.0, a.valueNumeric!!, 0.0001)
        assertEquals("More than half", a.valueText)
    }

    @Test fun `a single multiple choice pick keeps a number, a multi pick does not`() {
        val question = q(1, SurveyQuestion.Type.MULTIPLE_CHOICE,
            options = listOf("A", "B", "C"))
        val one = question.toAnswer(AnswerDraft(selected = setOf(1)))
        assertEquals(1.0, one.valueNumeric!!, 0.0001)
        assertEquals("B", one.valueText)

        val many = question.toAnswer(AnswerDraft(selected = setOf(2, 0)))
        assertNull("a multi-pick has no single number", many.valueNumeric)
        assertEquals("options join in index order", "A; C", many.valueText)
    }

    @Test fun `free text is trimmed`() {
        val question = q(1, SurveyQuestion.Type.FREE_RESPONSE)
        assertEquals("said", question.toAnswer(AnswerDraft(text = "  said  ")).valueText)
    }

    @Test fun `a date is stored as an ISO day in UTC`() {
        val question = q(1, SurveyQuestion.Type.DATE)
        // 2026-07-07T00:00:00Z exactly, as a picker reports it.
        val millis = 1783382400000L
        assertEquals("2026-07-07", question.toAnswer(AnswerDraft(dateMillis = millis)).valueText)
    }

    @Test fun `a time is zero padded on a 24 hour clock`() {
        val question = q(1, SurveyQuestion.Type.TIME)
        assertEquals("09:05",
            question.toAnswer(AnswerDraft(timeHour = 9, timeMinute = 5)).valueText)
        assertEquals("14:30",
            question.toAnswer(AnswerDraft(timeHour = 14, timeMinute = 30)).valueText)
    }

    // ── Reading back ────────────────────────────────────────────────────────

    @Test fun `a likert answer reads as its number and its label`() {
        val question = q(1, SurveyQuestion.Type.LIKERT, min = 0, max = 3,
            labels = listOf("Not at all", "Several days", "More than half", "Nearly every day"))
        val a = question.toAnswer(AnswerDraft(scalePoint = 1))
        assertEquals("1 · Several days", a.display(question))
    }

    @Test fun `a whole number does not read with a decimal tail`() {
        val question = q(1, SurveyQuestion.Type.NUMERIC)
        assertEquals("7", question.toAnswer(AnswerDraft(numericText = "7")).display(question))
    }

    @Test fun `labels fall back to the point number when unlabelled`() {
        val bare = q(1, SurveyQuestion.Type.LIKERT, min = 1, max = 5)
        assertEquals("3", bare.labelForPoint(3))
        assertEquals(listOf(1, 2, 3, 4, 5), bare.scalePoints)
    }

    // ── Round trip through the portable form ────────────────────────────────

    @Test fun `a survey survives encode and decode`() {
        val original = Survey(
            title = "PHQ-9",
            description = "over the last 2 weeks",
            questions = listOf(
                q(1, SurveyQuestion.Type.LIKERT, required = true, min = 0, max = 3,
                    labels = listOf("Not at all", "Several days", "More than half", "Nearly every day")),
                q(2, SurveyQuestion.Type.MULTIPLE_CHOICE, options = listOf("A", "B")),
                q(3, SurveyQuestion.Type.FREE_RESPONSE),
            ),
        )
        val back = SurveyCodec.decode(SurveyCodec.encode(original))!!
        assertEquals(original.title, back.title)
        assertEquals(original.description, back.description)
        assertEquals(original.questions.map { it.prompt }, back.questions.map { it.prompt })
        assertEquals(original.questions.map { it.type }, back.questions.map { it.type })
        assertEquals(original.questions[0].pointLabels, back.questions[0].pointLabels)
        assertEquals(original.questions[0].scaleMin, back.questions[0].scaleMin)
        assertTrue(back.questions[0].isRequired)
        assertEquals(original.questions[1].options, back.questions[1].options)
    }

    @Test fun `decoding rejects text that is not a survey`() {
        assertNull(SurveyCodec.decode("not json"))
        assertNull(SurveyCodec.decode("""{"fmt":"something.else","title":"x"}"""))
        assertNull("a survey needs a title", SurveyCodec.decode("""{"fmt":"eumeter.survey","v":1}"""))
    }
}
