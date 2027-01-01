package com.eumeter.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.SurveyOps
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.SessionDesk
import com.eumeter.desktop.ui.SessionsPane
import com.eumeter.desktop.ui.SessionsPlace
import com.eumeter.desktop.ui.SurveyAdapter
import com.eumeter.ui.room.SessionDoors
import com.eumeter.ui.room.SessionFind
import com.eumeter.ui.room.SessionPage
import com.eumeter.ui.room.SessionRecord
import com.eumeter.ui.room.sessionList
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A room's past sessions through the desktop's real files: what is written while one runs and after it, and what its
 * page then says (T76 to T79). Everything in it is made up. SHOT_DIR: pictures of the pages, phone and computer wide.
 */
class SessionRecordsDeskTest {
    private lateinit var folder: File
    private lateinit var s: DesktopStore
    private lateinit var room: JSONObject
    private val min = 60_000L

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-sessions-test").toFile()
        s = DesktopStore(folder, "desk-1", "desk", roomMode = true).also { it.load() }
        room = s.newRow(T.ROOMS) { put("name", "Writing room"); put("config", "{}") }
        s.roomUid = room.optString("uid")
    }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun session(uid: String) = s.row(T.SESSIONS, uid)!!
    private fun start() = Ops.startSession(s, s.roomUid).optString("uid")
    private fun lastEntry(metric: JSONObject) = s.entriesOf(metric.optString("uid")).filter { !it.optBoolean("isReset") }.maxByOrNull { it.optLong("timestamp") }!!
    private fun records() = SessionDesk.records(s)

    // ── T79: what is written belongs to its session ──

    @Test fun `a note left open when its session ended saves the rest on that session`() {
        val note = Ops.createMetric(s, "Draft", "NOTE")
        val uid = start()
        val v1 = Ops.appendStandingVersion(s, note, "first")
        assertEquals(uid, v1.strOrNull("sessionUid"))
        Ops.endSession(s, session(uid))
        val v2 = Ops.appendStandingVersion(s, note, "first and the rest", parents = listOf(v1.optString("uid")))
        assertEquals(uid, v2.strOrNull("sessionUid"))
        val shown = records().single().notes.single()
        assertEquals("first and the rest", shown.text)
        assertEquals(2, shown.piece.versions.size)
    }

    // ── T88: a past session's note, changed from its history ──

    @Test fun `an older edit of a past session changed later shows on that session, and no session is made`() {
        val note = Ops.createMetric(s, "Draft", "NOTE")
        val uid = start()
        val now = System.currentTimeMillis()
        val v1 = Ops.appendStandingVersion(s, note, "Boat").optString("uid")
        s.editRow(T.ENTRIES, v1) { put("timestamp", now - 50 * min) }
        val v2 = Ops.appendStandingVersion(s, note, "Boat\nQuay", parents = listOf(v1)).optString("uid")
        s.editRow(T.ENTRIES, v2) { put("timestamp", now - 40 * min) }
        s.editRow(T.SESSIONS, uid) { put("startedAt", now - 60 * min); put("endedAt", now - 30 * min) }
        val later = start()
        Ops.appendStandingVersion(s, note, "another evening")
        val written = Ops.savePastVersion(s, v1, "Rope\nBoat")
        assertTrue(written != v1)
        assertEquals("Boat", s.row(T.ENTRIES, v1)!!.optString("valueText"))
        assertEquals(listOf(later, uid), records().map { it.row.key })
        assertEquals("Rope\nBoat\nQuay", records().last().notes.single().text)
        assertEquals("another evening", records().first().notes.single().text)
        assertEquals("the last is changed where it stands", written, Ops.savePastVersion(s, written, "Rope"))
        assertEquals("Rope", records().last().notes.single().text)
    }

    @Test fun `a past entry added while a session runs is not that session's`() {
        val m = Ops.createMetric(s, "Cups", "INTEGER")
        start()
        Ops.logEntry(s, m, valueInt = 3, timestamp = System.currentTimeMillis() - 90 * min, isBackfill = true)
        assertNull(lastEntry(m).strOrNull("sessionUid"))
        Ops.logEntry(s, m, valueInt = 4)
        assertEquals(1, records().single().metrics.single().entries.size)
    }

    @Test fun `a pulse in a session is on its page`() {
        start()
        Ops.logPulse(s, 62, "steady", null)
        assertEquals("pulse 62 · steady", records().single().captures.single().text)
    }

    // ── T78: a pause that was written through ──

    @Test fun `recording ends a pause left on`() {
        val note = Ops.createMetric(s, "Draft", "NOTE")
        val uid = start()
        val now = System.currentTimeMillis()
        s.editRow(T.SESSIONS, uid) { put("startedAt", now - 90 * min); put("pauseStartedAt", now - 60 * min) }
        Ops.appendStandingVersion(s, note, "back at it")
        assertTrue(session(uid).isNull("pauseStartedAt"))
        assertEquals(60.0, session(uid).optLong("pausedAccumMs") / min.toDouble(), 0.1)
    }

    @Test fun `a session paused, written in and ended is not 0 minutes, also where the rows are wrong already`() {
        val note = Ops.createMetric(s, "Draft", "NOTE")
        val uid = start()
        val now = System.currentTimeMillis()
        // as it was stored before: paused a minute in, never resumed, all the rest counted as paused
        val v = Ops.appendStandingVersion(s, note, "the whole evening's work")
        s.editRow(T.ENTRIES, v.optString("uid")) { put("timestamp", now - 10 * min) }
        s.editRow(T.SESSIONS, uid) {
            put("startedAt", now - 120 * min); put("endedAt", now); put("pausedAccumMs", 119 * min)
            put("pauses", "[[${now - 119 * min},$now]]"); put("pauseStartedAt", JSONObject.NULL)
        }
        val before = session(uid).toString()
        val r = records().single()
        assertEquals(11 * min, r.length!!.ranMs!!)
        assertEquals("no stored row is rewritten by reading it", before, session(uid).toString())
    }

    // ── T77: the start survey ──

    private fun survey(vararg qs: SurveyQuestion) = SurveyOps.createSurvey(s, "Before you write", questions = qs.toList()).also { sv ->
        s.editRow(T.ROOMS, s.roomUid) { put("startSurveyUid", sv.optString("uid")) }
    }
    private fun begin(sv: JSONObject, vararg answers: Pair<Double?, String?>): String {
        val qs = SurveyAdapter(s).surveyByUid(sv.optString("uid"))!!.questions
        return Ops.startSessionWithSurvey(s, s.roomUid, sv, qs.zip(answers.toList()).map { (q, a) -> SurveyAnswer(questionId = q.id, valueNumeric = a.first, valueText = a.second) })!!.optString("uid")
    }
    private val mood = SurveyQuestion(prompt = "How are you now?", type = SurveyQuestion.Type.LIKERT, scaleMin = 1, scaleMax = 5)
    private val aim = SurveyQuestion(prompt = "What is this session for?", type = SurveyQuestion.Type.FREE_RESPONSE)

    @Test fun `a session shows what its start survey was answered with`() {
        begin(survey(mood, aim), 4.0 to "Good", null to "the harbour chapter")
        val st = records().single().start!!
        assertEquals("Before you write", st.title)
        assertEquals(listOf("How are you now?" to "4: Good", "What is this session for?" to "the harbour chapter"), st.said.map { it.prompt to it.answer })
    }

    @Test fun `a survey made on the computer names its question types as the phone reads them`() {
        survey(mood, aim)
        assertEquals(listOf("likert", "text"), s.rows(T.QUESTIONS).sortedBy { it.optInt("sortOrder") }.map { it.optString("type") })
    }

    @Test fun `answers keep their questions when the survey is edited afterwards`() {
        val sv = survey(mood, aim)
        begin(sv, 4.0 to "Good", null to "the harbour chapter")
        SurveyOps.updateSurvey(s, sv, "Before you write", null, listOf(aim.copy(prompt = "And what for?")))
        assertEquals(listOf("4: Good", "the harbour chapter"), records().single().start!!.said.map { it.answer })
    }

    @Test fun `a link lost on the way is found again by the time of the answers`() {
        val uid = begin(survey(aim), null to "the harbour chapter")
        s.editRow(T.SESSIONS, uid) { put("paramsJson", JSONObject.NULL); put("startSurveyResponseUid", JSONObject.NULL) }
        val st = records().single().start!!
        assertTrue(st.byTime)
        assertEquals("the harbour chapter", st.said.single().answer)
    }

    // ── what the pages look like ──

    private val long = """
        # The harbour chapter
        She comes back on the evening boat and nobody is at the quay. Keep the light low, the ropes wet, and *say nothing* about the letter yet.

        ## What has to happen
        - the boat is late, and the clerk has already closed his window
          - he leaves the lamp on, which she takes for a welcome and which is only habit
        - she reads the board twice
        - [x] the dog from chapter two
        - [ ] decide whether the brother is there

        ## Loose lines
        > A harbour is a street that has changed its mind.

        The second scene can start in the kitchen. I want the **smell of paraffin** before anyone speaks, and the chair that is still pulled out from the table.
    """.trimIndent()

    private fun madeUp() {
        val note = Ops.createMetric(s, "Session notes", "NOTE")
        val list = Ops.createMetric(s, "To do next", "TODO")
        val words = Ops.createMetric(s, "Words written", "INTEGER")
        val sv = survey(mood, aim, SurveyQuestion(prompt = "Anything in the way?", type = SurveyQuestion.Type.FREE_RESPONSE))
        data class Day(val ago: Int, val long: Int, val aim: String, val text: String, val words: Long?)
        listOf(
            Day(9, 42, "warm up, no aim", "Three false starts and one good sentence.", 210),
            Day(5, 95, "the brother's letter", "The letter is shorter than I thought. It should not explain itself.", 640),
            Day(1, 128, "finish the harbour chapter", long, 1480),
        ).forEach { d ->
            val uid = begin(sv, 4.0 to "Good", null to d.aim, null to null)
            val at = 1_798_000_000_000L - d.ago * 1440 * min
            var v = Ops.appendStandingVersion(s, note, d.text.take(40))
            s.editRow(T.ENTRIES, v.optString("uid")) { put("timestamp", at + 12 * min) }
            v = Ops.appendStandingVersion(s, note, d.text, parents = listOf(v.optString("uid")))
            s.editRow(T.ENTRIES, v.optString("uid")) { put("timestamp", at + (d.long - 4) * min) }
            val t = Ops.appendStandingVersion(s, list, "- [x] read yesterday's page\n- [ ] ask Mara about ferries")
            s.editRow(T.ENTRIES, t.optString("uid")) { put("timestamp", at + 20 * min) }
            d.words?.let { w -> Ops.logEntry(s, words, valueInt = w, note = "by the counter"); s.editRow(T.ENTRIES, lastEntry(words).optString("uid")) { put("timestamp", at + (d.long - 2) * min) } }
            val p = Ops.logPulse(s, 64, "steady", null)
            s.editRow(T.PULSES, p.optString("uid")) { put("timestamp", at + 30 * min) }
            Ops.endSession(s, session(uid))
            s.editRow(T.SESSIONS, uid) { put("startedAt", at); put("endedAt", at + d.long * min); if (d.ago == 5) { put("pausedAccumMs", 15 * min); put("pauses", "[[${at + 40 * min},${at + 55 * min}]]") } }
        }
    }

    private fun shot(name: String, width: Int, height: Int, density: Float, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width, height, Density(density)) {
            EumeterTheme { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.fillMaxSize()) { content() } } }
        }
        try {
            repeat(30) { scene.render(it * 32_000_000L).close(); Thread.sleep(15) }
            val png = scene.render(2_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            System.getenv("SHOT_DIR")?.let { File(it, "$name.png").writeBytes(png) }
        } finally { scene.close() }
    }

    @Test fun `the pages draw, and a find opens the note at the words`() {
        madeUp()
        val rs: List<SessionRecord> = records()
        assertEquals("finish the harbour chapter", rs.first().line)
        val hits = SessionFind.find(rs, "paraffin")
        assertEquals("Session notes", hits.single().places.single().label)
        val door = SessionDoors(openNote = { _, _ -> }, openMetric = {}, editEntry = { _, _ -> })
        val page = Modifier.padding(horizontal = 16.dp)
        shot("phone-session", 824, 1784, 2f) { SessionPage(rs[0], "Writing room", door, {}, page) }
        shot("phone-session-found", 824, 1784, 2f) { SessionPage(rs[0], "Writing room", door, {}, page, find = "paraffin", at = hits.single().places.single().anchor) }
        val long = rs[0].copy(notes = rs[0].notes.map { it.copy(text = (1..60).joinToString("\n\n") { n -> "$n. The tide was out and the boats lay on their sides, and she counted them twice." }) })
        shot("phone-session-long", 824, 1784, 2f) { SessionPage(long, "Writing room", door, {}, page) }
        shot("phone-list", 824, 1784, 2f) { LazyColumn(page) { sessionList(rs, "", {}, null) { _, _ -> } } }
        shot("phone-find", 824, 1784, 2f) { LazyColumn(page) { sessionList(rs, "harbour", {}, SessionFind.find(rs, "harbour")) { _, _ -> } } }
        shot("desktop-list", 1000, 700, 1f) { SessionsPane(SessionsPlace(s, "Writing room", 1, null), {}, onTimeline = {}) }
        shot("desktop-session", 1000, 900, 1f) { SessionsPane(SessionsPlace(s, "Writing room", 1, rs[1].row.key), {}) }
    }
}
