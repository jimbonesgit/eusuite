package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.SurveyOps
import com.eumeter.desktop.ui.SurveyAdapter
import com.eumeter.ui.survey.AnswerDraft
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.ui.survey.answersFrom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Surveys on the desktop, end to end.
 *
 * The point of these is that the desktop writes rows the PHONE will accept.
 * The two are writing into the same five tables and the merge engine settles
 * them by uid, so a missing `surveyUid` twin or a differently-named column is
 * not a cosmetic slip — it is a row the phone silently drops, or a question
 * that reattaches to the wrong survey after a sync.
 */
class SurveyOpsTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-surveys").toFile()
        store = DesktopStore(folder, writerId = "desk-1", deviceName = "desk")
        store.load()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun sampleQuestions() = listOf(
        SurveyQuestion(
            id = -1, prompt = "How often?", type = SurveyQuestion.Type.LIKERT,
            isRequired = true, scaleMin = 0, scaleMax = 3,
            pointLabels = listOf("Not at all", "Several days", "More than half", "Nearly every day"),
        ),
        SurveyQuestion(
            id = -2, prompt = "Which apply?", type = SurveyQuestion.Type.MULTIPLE_CHOICE,
            options = listOf("A", "B", "C"), allowMultiple = true,
        ),
        SurveyQuestion(id = -3, prompt = "Anything else?", type = SurveyQuestion.Type.FREE_RESPONSE),
    )

    // ── Definition ──────────────────────────────────────────────────────────

    @Test fun `a created survey reads back with its questions in order`() {
        SurveyOps.createSurvey(store, "PHQ-ish", "last 2 weeks", sampleQuestions())

        val survey = SurveyAdapter(store).surveys().single()
        assertEquals("PHQ-ish", survey.title)
        assertEquals("last 2 weeks", survey.description)
        assertEquals(
            listOf("How often?", "Which apply?", "Anything else?"),
            survey.questions.map { it.prompt },
        )
    }

    @Test fun `question config survives the round trip through the record`() {
        SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val q = SurveyAdapter(store).surveys().single().questions

        // Likert bounds and labels are stored in config, not columns.
        assertEquals(0, q[0].scaleMin)
        assertEquals(3, q[0].scaleMax)
        assertEquals(listOf("Not at all", "Several days", "More than half", "Nearly every day"),
            q[0].pointLabels)
        assertTrue(q[0].isRequired)
        // Options and the multi flag likewise.
        assertEquals(listOf("A", "B", "C"), q[1].options)
        assertTrue(q[1].allowMultiple)
        assertFalse(q[2].isRequired)
    }

    @Test fun `every question names its survey by uid, not only by id`() {
        val survey = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val surveyUid = survey.optString("uid")
        assertTrue(surveyUid.isNotBlank())

        val questions = store.rows("surveyQuestions")
        assertEquals(3, questions.size)
        questions.forEach {
            assertEquals(
                "a question must name its survey portably or it reattaches wrongly after sync",
                surveyUid, it.optString("surveyUid"),
            )
        }
    }

    @Test fun `editing replaces questions but keeps the old ones findable`() {
        val survey = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val originalUids = store.rows("surveyQuestions").map { it.optString("uid") }.toSet()

        SurveyOps.updateSurvey(
            store, survey, "s renamed", null,
            listOf(SurveyQuestion(id = -1, prompt = "only one now",
                type = SurveyQuestion.Type.FREE_RESPONSE)),
        )

        val adapter = SurveyAdapter(store)
        val updated = adapter.surveys().single()
        assertEquals("s renamed", updated.title)
        assertEquals(listOf("only one now"), updated.questions.map { it.prompt })

        // The old question ROWS still exist, tombstoned — a past response has
        // to be able to find the question it was actually given.
        originalUids.forEach { uid ->
            val row = store.row("surveyQuestions", uid)
            assertNotNull("question row $uid must survive an edit", row)
            assertTrue("and be tombstoned rather than removed", row!!.has("deletedAt"))
        }
    }

    // ── Taking one ──────────────────────────────────────────────────────────

    @Test fun `a sitting records its answers against the questions asked`() {
        val surveyRow = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val adapter = SurveyAdapter(store)
        val survey = adapter.surveys().single()
        val q = survey.questions

        val drafts = mapOf(
            q[0].id to AnswerDraft(scalePoint = 2),
            q[1].id to AnswerDraft(selected = setOf(0, 2)),
            q[2].id to AnswerDraft(text = "  a note  "),
        )
        val uidOf = store.rows("surveyQuestions")
            .filter { it.optString("surveyUid") == surveyRow.optString("uid") }
            .associate { it.optLong("id") to it.optString("uid") }

        SurveyOps.submitResponse(store, surveyRow, survey.answersFrom(drafts), uidOf)

        val response = adapter.responsesFor(surveyRow.optString("uid")).single()
        assertEquals(3, response.answers.size)
        val byQuestion = response.answers.associateBy { it.questionId }
        assertEquals(2.0, byQuestion.getValue(q[0].id).valueNumeric!!, 0.0001)
        assertEquals("More than half", byQuestion.getValue(q[0].id).valueText)
        assertEquals("A; C", byQuestion.getValue(q[1].id).valueText)
        assertEquals("a note", byQuestion.getValue(q[2].id).valueText)
    }

    @Test fun `every answer names its question and response by uid`() {
        val surveyRow = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val survey = SurveyAdapter(store).surveys().single()
        val uidOf = store.rows("surveyQuestions")
            .filter { it.optString("surveyUid") == surveyRow.optString("uid") }
            .associate { it.optLong("id") to it.optString("uid") }
        val response = SurveyOps.submitResponse(
            store, surveyRow,
            survey.answersFrom(mapOf(survey.questions[2].id to AnswerDraft(text = "x"))),
            uidOf,
        )

        val answer = store.rows("answers").single()
        assertEquals(response.optString("uid"), answer.optString("responseUid"))
        assertTrue("the answer must name its question portably",
            answer.optString("questionUid").isNotBlank())
        assertEquals(surveyRow.optString("uid"), response.optString("surveyUid"))
    }

    @Test fun `unanswered optional questions record nothing at all`() {
        val surveyRow = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val survey = SurveyAdapter(store).surveys().single()
        // Answer only the required one.
        val drafts = mapOf(survey.questions[0].id to AnswerDraft(scalePoint = 1))
        SurveyOps.submitResponse(store, surveyRow, survey.answersFrom(drafts), emptyMap())

        assertEquals("a survey records what was said, not a row per prompt",
            1, store.rows("answers").size)
    }

    // ── Survey as a metric ──────────────────────────────────────────────────

    @Test fun `a sitting also logs against the survey's metric`() {
        val surveyRow = SurveyOps.createSurvey(store, "Mood", null, sampleQuestions())
        val metric = SurveyOps.createMetricForSurvey(store, surveyRow)
        val survey = SurveyAdapter(store).surveys().single()

        SurveyOps.submitResponse(
            store, surveyRow,
            survey.answersFrom(mapOf(survey.questions[0].id to AnswerDraft(scalePoint = 1))),
            emptyMap(),
            metric = metric,
        )

        // Without this entry a survey panel looks never-used however often it
        // is answered — it is what gives the panel goals, colours and resets.
        val entry = store.rows("metricEntries").single()
        assertEquals(metric.optString("uid"), entry.optString("metricUid"))
        assertTrue(entry.optBoolean("valueBool"))
    }

    @Test fun `the survey metric is found by uid and pairs only once`() {
        val surveyRow = SurveyOps.createSurvey(store, "Mood", null, sampleQuestions())
        assertNull("surveys are not automatically metrics",
            SurveyOps.metricForSurvey(store, surveyRow))

        val metric = SurveyOps.createMetricForSurvey(store, surveyRow)
        assertEquals(surveyRow.optString("uid"), metric.optString("surveyUid"))
        assertEquals(metric.optString("uid"),
            SurveyOps.metricForSurvey(store, surveyRow)?.optString("uid"))
    }

    @Test fun `a colliding metric name is suffixed rather than duplicated`() {
        com.eumeter.desktop.store.Ops.createMetric(store, name = "Mood", inputType = "BOOLEAN")
        val surveyRow = SurveyOps.createSurvey(store, "Mood", null, sampleQuestions())
        val metric = SurveyOps.createMetricForSurvey(store, surveyRow)
        assertEquals("Mood (2)", metric.optString("name"))
    }

    // ── Deletion ────────────────────────────────────────────────────────────

    @Test fun `deleting a survey keeps the responses already recorded`() {
        val surveyRow = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val survey = SurveyAdapter(store).surveys().single()
        SurveyOps.submitResponse(
            store, surveyRow,
            survey.answersFrom(mapOf(survey.questions[2].id to AnswerDraft(text = "said"))),
            emptyMap(),
        )

        SurveyOps.deleteSurvey(store, surveyRow)

        assertTrue("the survey is gone", SurveyAdapter(store).surveys().isEmpty())
        // What someone actually answered, on a day, is RECORD.
        assertEquals(1, SurveyAdapter(store).responsesFor(surveyRow.optString("uid")).size)
    }

    @Test fun `deleting a response takes its answers with it`() {
        val surveyRow = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val survey = SurveyAdapter(store).surveys().single()
        val response = SurveyOps.submitResponse(
            store, surveyRow,
            survey.answersFrom(mapOf(survey.questions[2].id to AnswerDraft(text = "said"))),
            emptyMap(),
        )

        SurveyOps.deleteResponse(store, response.optString("uid"))

        assertTrue(SurveyAdapter(store).responsesFor(surveyRow.optString("uid")).isEmpty())
        assertTrue(store.rows("answers").all { it.has("deletedAt") })
    }

    // ── Import / export ─────────────────────────────────────────────────────

    @Test fun `an imported survey is a real survey in this record`() {
        val portable = """
            {"fmt":"eumeter.survey","v":1,"title":"GAD-ish","desc":"d","q":[
              {"t":"likert","p":"Nervous?","min":0,"max":3,"req":true},
              {"t":"choice","p":"Which?","opts":["X","Y"],"multi":true},
              {"t":"text","p":"Notes"}]}
        """.trimIndent()

        assertNotNull(SurveyOps.importSurvey(store, portable))

        val survey = SurveyAdapter(store).surveys().single()
        assertEquals("GAD-ish", survey.title)
        assertEquals(listOf("Nervous?", "Which?", "Notes"), survey.questions.map { it.prompt })
        assertTrue(survey.questions[0].isRequired)
        assertEquals(0, survey.questions[0].scaleMin)
        assertEquals(listOf("X", "Y"), survey.questions[1].options)
        assertTrue(survey.questions[1].allowMultiple)
    }

    @Test fun `importing junk changes nothing`() {
        assertNull(SurveyOps.importSurvey(store, "not a survey"))
        assertTrue(SurveyAdapter(store).surveys().isEmpty())
    }

    @Test fun `export then import reproduces the survey`() {
        SurveyOps.createSurvey(store, "Round trip", "desc", sampleQuestions())
        val original = SurveyAdapter(store).surveys().single()

        val other = DesktopStore(
            Files.createTempDirectory("eumeter-surveys-2").toFile(),
            writerId = "desk-2", deviceName = "other",
        ).also { it.load() }
        SurveyOps.importSurvey(other, SurveyOps.exportSurvey(original))

        val copy = SurveyAdapter(other).surveys().single()
        assertEquals(original.title, copy.title)
        assertEquals(original.description, copy.description)
        assertEquals(original.questions.map { it.prompt }, copy.questions.map { it.prompt })
        assertEquals(original.questions.map { it.type }, copy.questions.map { it.type })
        assertEquals(original.questions[0].pointLabels, copy.questions[0].pointLabels)
        assertEquals(original.questions[1].options, copy.questions[1].options)
    }

    // ── Durability ──────────────────────────────────────────────────────────

    @Test fun `surveys and sittings survive a reload from the folder`() {
        val surveyRow = SurveyOps.createSurvey(store, "s", null, sampleQuestions())
        val survey = SurveyAdapter(store).surveys().single()
        SurveyOps.submitResponse(
            store, surveyRow,
            survey.answersFrom(mapOf(survey.questions[2].id to AnswerDraft(text = "kept"))),
            emptyMap(),
        )
        store.save()

        val reopened = DesktopStore(folder, writerId = "desk-1", deviceName = "desk").also { it.load() }
        val adapter = SurveyAdapter(reopened)
        assertEquals("s", adapter.surveys().single().title)
        val response = adapter.responsesFor(surveyRow.optString("uid")).single()
        assertEquals("kept", response.answers.single().valueText)
    }
}
