package com.eumeter.ui.room

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.ui.survey.SurveySitting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A past session put together from its rows (T76, T77, T79): every rule both sides' pages stand on. */
class SessionRecordTest {
    private val min = 60_000L
    private val t0 = 1_790_000_000_000L
    private val one = SessionRow("s1", t0, t0 + 60 * min)
    private val two = SessionRow("s2", t0 + 1440 * min, t0 + 1500 * min)
    private fun v(key: String, at: Long, session: String?, text: Boolean = true) = NoteMark(key, 7, at, session, false, text)
    private fun reset(at: Long) = NoteMark("r$at", 7, at, null, true, false)

    // ── notes ──
    @Test fun `a note's last version in the session is the one shown, its edits counted`() {
        val p = SessionRecords.pieces(listOf(v("a", t0 + min, "s1"), v("b", t0 + 2 * min, "s1"), v("c", t0 + 3 * min, "s1")), listOf(one, two), true).single()
        assertEquals("c", p.final)
        assertEquals(listOf("a", "b", "c"), p.versions)
        assertFalse(p.later)
    }

    @Test fun `what was submitted in a session stays readable when writing went on`() {
        val ps = SessionRecords.pieces(listOf(v("a", t0 + min, "s1"), reset(t0 + 2 * min), v("b", t0 + 3 * min, "s1")), listOf(one), true)
        assertEquals(listOf("a", "b"), ps.map { it.final })
    }

    @Test fun `an edit saved after the end with no session shows on the session it edits`() {
        // the room clears at the end (a reset), and the note left open is saved a minute later
        val ps = SessionRecords.pieces(listOf(v("a", t0 + min, "s1"), reset(t0 + 60 * min), v("b", t0 + 61 * min, null).copy(from = listOf("a"))), listOf(one, two), true)
        assertEquals(1, ps.size)
        assertEquals("b", ps.single().final)
        assertEquals("s1", ps.single().session)
        assertTrue(ps.single().later)
    }

    @Test fun `something new written after the room cleared is not the old session's`() {
        val ps = SessionRecords.pieces(listOf(v("a", t0 + min, "s1"), reset(t0 + 60 * min), v("b", t0 + 900 * min, null)), listOf(one, two), true)
        assertEquals(listOf("a"), ps.single().versions)
    }

    @Test fun `where a room carries its notes on, an edit after the end is nobody's`() {
        val ps = SessionRecords.pieces(listOf(v("a", t0 + min, "s1"), v("b", t0 + 61 * min, null)), listOf(one), false)
        assertEquals("a", ps.single().final)
    }

    @Test fun `a version of another room's or a discarded session is not given away`() {
        val ps = SessionRecords.pieces(listOf(v("a", t0 + min, "s1"), v("x", t0 + 2 * min, "gone"), v("b", t0 + 3 * min, null)), listOf(one), true)
        assertEquals(listOf("a"), ps.single().versions)
    }

    @Test fun `a note emptied at the end shows what it held, and says so`() {
        val p = SessionRecords.pieces(listOf(v("a", t0 + min, "s1"), v("b", t0 + 2 * min, "s1", text = false)), listOf(one), true).single()
        assertEquals("a", p.final)
        assertEquals(t0 + 2 * min, p.emptiedAt)
        assertTrue(SessionRecords.pieces(listOf(v("b", t0 + 2 * min, "s1", text = false)), listOf(one), true).isEmpty())
    }

    // ── the start survey ──
    private fun sitting(key: String, id: Long, at: Long, survey: String = "sv", deleted: Boolean = false) = SessionRecords.Sitting(key, id, key, survey, at, deleted)

    @Test fun `the answers are found by the link's uid, and the number only where there is no uid`() {
        val byUid = one.copy(paramsJson = """{"startSurveyResponseId":5,"startSurveyResponseUid":"B"}""")
        val byId = two.copy(paramsJson = """{"startSurveyResponseId":5}""")
        val l = SessionRecords.links(listOf(byUid, byId), listOf(sitting("A", 5, two.startedAt - 1000), sitting("B", 6, t0 - 1000)), "sv")
        assertEquals("B", l["s1"]!!.sitting)
        assertEquals("A", l["s2"]!!.sitting)
    }

    @Test fun `a lost link is found by the time, once, and said`() {
        val l = SessionRecords.links(listOf(one, two), listOf(sitting("A", 1, t0 - 3000), sitting("other", 2, two.startedAt - 3000, survey = "x")), "sv")
        assertEquals(SessionRecords.Link("A", byTime = true), l["s1"])
        assertNull(l["s2"])
    }

    @Test fun `answers that have not arrived are said to be away, deleted ones are not shown`() {
        val s = one.copy(paramsJson = """{"startSurveyResponseUid":"A"}""")
        assertEquals(SessionRecords.Link(null), SessionRecords.links(listOf(s), emptyList(), "sv")["s1"])
        assertNull(SessionRecords.links(listOf(s), listOf(sitting("A", 1, t0 - 10, deleted = true)), "sv")["s1"])
    }

    @Test fun `a question taken out of the survey since keeps its answer`() {
        val old = SurveyQuestion(1, "How are you?", SurveyQuestion.Type.LIKERT)
        val new = SurveyQuestion(2, "How are you?", SurveyQuestion.Type.LIKERT)
        val said = SurveySitting.said(listOf(SurveySitting.Asked(old, true), SurveySitting.Asked(new, false)), listOf(SurveyAnswer(0, 1, 4.0, "Good")))
        assertEquals(listOf(SurveySitting.Said("How are you?", "4: Good")), said)
    }

    @Test fun `a question passed over says so, and a lost type loses no answer`() {
        val qs = listOf(SurveyQuestion(1, "a", SurveyQuestion.Type.FREE_RESPONSE), SurveyQuestion(2, "b", SurveyQuestion.Type.NUMERIC))
        assertEquals(listOf("3", null), SurveySitting.said(qs.map { SurveySitting.Asked(it, false) }, listOf(SurveyAnswer(0, 1, 3.0, null))).map { it.answer })
    }

    @Test fun `the app's own numbers are never shown as answers`() {
        assertTrue(SessionRecords.oldAnswers("""{"startSurveyId":3,"startSurveyResponseId":12,"startSurveyResponseUid":"u"}""").isEmpty())
        assertEquals(listOf(SurveySitting.Said("Goal", "finish")), SessionRecords.oldAnswers("""{"Goal":"finish","startSurveyId":3}"""))
    }

    // ── the whole ──
    private fun build(): List<SessionRecord> {
        val pieces = SessionRecords.pieces(listOf(v("a", t0 + 5 * min, "s1"), v("b", t0 + 50 * min, "s1")), listOf(one, two), true)
        return SessionRecords.all(
            listOf(one.copy(pausedAccumMs = 55 * min, pauses = "[[${t0 + 5 * min},${t0 + 60 * min}]]"), two),
            mapOf(7L to SessionRecords.Named("Session notes", PanelInputType.NOTE), 8L to SessionRecords.Named("Cups", PanelInputType.INTEGER)),
            pieces, mapOf("b" to PanelEntry(metricId = 7, timestamp = t0 + 50 * min, valueText = "# Plan\nwe spoke of the harbour")),
            listOf(SessionRecords.Row("e", "s2", PanelEntry(metricId = 8, timestamp = two.startedAt + min, valueInt = 2))),
            emptyMap(), mapOf("s1" to StartAnswers("Before we start", listOf(SurveySitting.Said("Mood", "4: Good"), SurveySitting.Said("What for?", "the harbour plan")))),
            emptyList(), mapOf("s1" to listOf(t0 + 5 * min, t0 + 50 * min)), now = two.endedAt!!,
        )
    }

    @Test fun `the newest session is first, and each says what tells it from another`() {
        val r = build()
        assertEquals(listOf("s2", "s1"), r.map { it.row.key })
        assertEquals("the harbour plan", r[1].line)
        assertEquals("Cups: 2", r[0].line)
    }

    @Test fun `a session paused and written in is as long as it was written in`() {
        // paused at 5 min and never resumed, a note saved at 50: it was not a session of 5 minutes
        assertTrue(build()[1].length!!.ranMs!! > 14 * min)
        assertEquals(60 * min, build()[1].length!!.spanMs)
    }

    @Test fun `a find needs every word, anywhere in the session, and names the places`() {
        val r = build()
        val hit = SessionFind.find(r, "harbour mood").single()
        assertEquals("s1", hit.record.row.key)
        assertEquals(listOf("start", "start", "note:b"), hit.places.map { it.anchor })
        assertTrue(hit.places.last().snippet.startsWith("Plan"))      // as the page draws it, not "# Plan"
        assertTrue(SessionFind.find(r, "harbour nothing").isEmpty())
        assertEquals("entry:e", SessionFind.find(r, "cups").single().places.single().anchor)
    }

    @Test fun `a long note is cut between lines and nothing of it is lost`() {
        val text = (1..400).joinToString("\n") { "line $it" + if (it % 7 == 0) "\n" else "" }
        assertEquals(text, noteParts(text).joinToString("\n"))
        assertEquals(1, noteParts("short").size)
    }

    @Test fun `a widget, a gap and a room's door hold no entries, a metric does`() {
        assertEquals(setOf(PanelInputType.WIDGET, PanelInputType.SPACER, PanelInputType.ROOM), PanelInputType.entries.filter { !it.holdsEntries }.toSet())
    }
}
