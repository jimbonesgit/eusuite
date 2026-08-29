package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.ui.SurveyAdapter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A SURVEY MADE ON THE PHONE MUST APPEAR ON THE DESKTOP.
 *
 * The desktop's Surveys area is a management screen, exactly like the
 * phone's "manage surveys" — not a list of survey-backed metrics. Every
 * survey in the record belongs there, whether or not a metric points at it
 * and whether or not it has ever been taken.
 */
class SurveyVisibilityTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-survey-visibility").toFile()
    }

    @After fun tearDown() { folder.deleteRecursively() }

    private fun seed(build: JSONObject.() -> Unit) {
        File(folder, "data.json").writeText(
            JSONObject().apply {
                put("version", 2)
                put("kind", "eumeter-data")
                build()
            }.toString(),
        )
        store = DesktopStore(folder, "desk", deviceName = "desk").also { it.load() }
    }

    /** A survey row exactly as the phone's export writes one. */
    private fun surveyRow(
        id: Long, uid: String, title: String, archived: Boolean = false,
    ) = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("description", JSONObject.NULL)
        .put("createdAt", 1_700_000_000_000L)
        .put("isArchived", archived)
        .put("uid", uid)
        .put("updatedAt", 1_000L)
        .put("writerId", "phone")

    private fun questionRow(id: Long, uid: String, surveyUid: String, prompt: String) =
        JSONObject()
            .put("id", id)
            .put("surveyId", 1)
            .put("prompt", prompt)
            .put("type", "SCALE")
            .put("config", JSONObject.NULL)
            .put("sortOrder", 0)
            .put("isRequired", true)
            .put("surveyUid", surveyUid)
            .put("uid", uid)
            .put("updatedAt", 1_000L)
            .put("writerId", "phone")

    @Test
    fun `a survey from the phone appears with its questions`() {
        seed {
            put("surveys", JSONArray().put(surveyRow(1, "s-1", "Morning check-in")))
            put(
                "surveyQuestions",
                JSONArray()
                    .put(questionRow(1, "q-1", "s-1", "How rested?"))
                    .put(questionRow(2, "q-2", "s-1", "How clear?")),
            )
        }
        val surveys = SurveyAdapter(store).surveys()
        assertEquals("the survey must be listed", 1, surveys.size)
        assertEquals("Morning check-in", surveys.single().title)
        assertEquals("with its questions attached", 2, surveys.single().questions.size)
    }

    @Test
    fun `a survey with no metric pointing at it still appears`() {
        // This is the reported case: nothing on the home grid references
        // it, and it must still be manageable.
        seed {
            put("surveys", JSONArray().put(surveyRow(1, "s-1", "Unused survey")))
            put("metrics", JSONArray())
        }
        assertEquals(1, SurveyAdapter(store).surveys().size)
    }

    @Test
    fun `a survey never taken still appears`() {
        seed {
            put("surveys", JSONArray().put(surveyRow(1, "s-1", "Never taken")))
            put("surveyResponses", JSONArray())
        }
        assertEquals(1, SurveyAdapter(store).surveys().size)
    }

    @Test
    fun `an archived survey is still listed, marked rather than hidden`() {
        seed {
            put("surveys", JSONArray().put(surveyRow(1, "s-1", "Old one", archived = true)))
        }
        val s = SurveyAdapter(store).surveys()
        assertEquals("archived surveys belong in a management screen", 1, s.size)
        assertTrue(s.single().isArchived)
    }

    @Test
    fun `a deleted survey is not listed`() {
        seed {
            put(
                "surveys",
                JSONArray().put(surveyRow(1, "s-1", "Gone").put("deletedAt", 123L)),
            )
        }
        assertTrue(SurveyAdapter(store).surveys().isEmpty())
    }

    @Test
    fun `questions survive a desktop save and reload`() {
        // The desktop rewrites data.json from its own tables; a table it
        // did not model would be silently dropped on that write.
        seed {
            put("surveys", JSONArray().put(surveyRow(1, "s-1", "Round trip")))
            put("surveyQuestions", JSONArray().put(questionRow(1, "q-1", "s-1", "Q?")))
        }
        store.save()

        val reopened = DesktopStore(folder, "desk", deviceName = "desk").also { it.load() }
        val surveys = SurveyAdapter(reopened).surveys()
        assertEquals("the survey survives the round trip", 1, surveys.size)
        assertEquals("and so do its questions", 1, surveys.single().questions.size)
    }

    @Test
    fun `a survey whose questions carry no surveyUid still appears`() {
        // Older records linked questions by NUMERIC surveyId only — the
        // portable twin came later. The survey itself must still be listed;
        // losing it because its questions predate a field would hide a
        // real survey with no way to notice.
        seed {
            put("surveys", JSONArray().put(surveyRow(1, "s-1", "Legacy links")))
            put(
                "surveyQuestions",
                JSONArray().put(
                    questionRow(1, "q-1", "s-1", "Q?").apply { remove("surveyUid") },
                ),
            )
        }
        val surveys = SurveyAdapter(store).surveys()
        assertEquals("the survey is still listed", 1, surveys.size)
        assertEquals(
            "and its questions are found by the numeric id",
            1, surveys.single().questions.size,
        )
    }

    @Test
    fun `a survey row with no uid is reported rather than silently dropped`() {
        // uid-less rows cannot be tracked by the sync engine, so the store
        // skips them. That is correct — but it must be VISIBLE, or a
        // survey simply vanishes with no explanation.
        seed {
            put(
                "surveys",
                JSONArray().put(surveyRow(1, "s-1", "No uid").apply { remove("uid") }),
            )
        }
        assertTrue("it cannot be listed", SurveyAdapter(store).surveys().isEmpty())
        assertTrue(
            "but the store must know it skipped something",
            store.uidlessRows > 0,
        )
    }
}
