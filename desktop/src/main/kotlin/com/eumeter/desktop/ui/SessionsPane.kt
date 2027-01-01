package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.sync.SessionLink
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.AudioPlayer
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import com.eumeter.ui.OnDismissRequest
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.note.HistoryVersion
import com.eumeter.ui.room.NoteMark
import com.eumeter.ui.room.NotePiece
import com.eumeter.ui.room.SessionCapture
import com.eumeter.ui.room.SessionDoors
import com.eumeter.ui.room.SessionPage
import com.eumeter.ui.room.SessionRecord
import com.eumeter.ui.room.SessionRecords
import com.eumeter.ui.room.SessionRow
import com.eumeter.ui.room.SessionWords
import com.eumeter.ui.room.StartAnswers
import com.eumeter.ui.room.rememberSessionFind
import com.eumeter.ui.room.sessionList
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyCodec
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.ui.survey.SurveySitting
import org.json.JSONObject
import java.io.File

/**
 * A room's sessions out of the room's own record (its folder is the only place they, their answers and their entries
 * are): the computer's side of ui-core SessionRecords, as the phone's SessionReader is the phone's. Keys are uids.
 */
internal object SessionDesk {
    fun records(store: DesktopStore, now: Long = System.currentTimeMillis()): List<SessionRecord> {
        fun live(table: String) = store.rows(table).filter { it.isLive }
        val sessionRows = live(T.SESSIONS)
        val uidOfId = sessionRows.associate { it.optLong("id") to it.optString("uid") }
        fun sessionOf(row: JSONObject): String? = row.strOrNull("sessionUid") ?: row.lngOrNull("sessionId")?.let { uidOfId[it] }
        val about = live(T.ANNOTATIONS).filter { it.optString("entryKind") == "ROOM_SESSION" }
            .associate { it.strOrNull("entryUid") to listOfNotNull(it.strOrNull("text"), it.strOrNull("tags")).filter { t -> t.isNotBlank() }.joinToString("\n") }
        val sessions = sessionRows.map { r ->
            SessionRow(
                r.optString("uid"), r.lngOrNull("startedAt") ?: r.timestampMs, r.lngOrNull("endedAt"), r.intOrNull("tzOffsetMin"),
                r.lngOrNull("pausedAccumMs") ?: 0L, r.lngOrNull("pauseStartedAt"), r.strOrNull("pauses"),
                paramsJson = r.strOrNull("startSurveyResponseUid")
                    ?.let { SessionLink.withResponse(r.strOrNull("paramsJson"), SessionLink.responseId(r.strOrNull("paramsJson")), it) } ?: r.strOrNull("paramsJson"),
                note = r.strOrNull("note") ?: about[r.optString("uid")],
            )
        }
        val room = live(T.ROOMS).firstOrNull { it.optString("uid") == store.roomUid } ?: live(T.ROOMS).firstOrNull()
        val config = runCatching { JSONObject(room?.strOrNull("config") ?: "{}") }.getOrElse { JSONObject() }

        val metricRows = live(T.METRICS)
        // the page's metrics are numbered here only to keep them apart: a number in a row is one device's
        val number = metricRows.withIndex().associate { (i, m) -> m.optString("uid") to i.toLong() }
        val names = metricRows.associate { m ->
            number.getValue(m.optString("uid")) to SessionRecords.Named(m.metricLabel(), runCatching { PanelInputType.valueOf(m.optString("inputType").uppercase()) }.getOrDefault(PanelInputType.STRING))
        }
        val entries = live(T.ENTRIES).filter { !it.optBoolean("isSummary") }.mapNotNull { e -> number[e.strOrNull("metricUid")]?.let { it to e } }
        val (noteRows, others) = entries.partition { (id, _) -> names.getValue(id).type.isNoteLike }
        val pieces = SessionRecords.pieces(
            noteRows.map { (id, e) -> NoteMark(e.optString("uid"), id, e.timestampMs, sessionOf(e), e.optBoolean("isReset"), !e.strOrNull("valueText").isNullOrBlank(),
                from = com.eumeter.app.domain.sync.VersionGraph.parentsOf(e.strOrNull("basedOnUids"))) },
            sessions, config.optBoolean("sessionCleanSlate", true),
        )
        val noteByUid = noteRows.associate { (id, e) -> e.optString("uid") to (id to e) }

        val responses = store.rows(T.RESPONSES)
        val links = SessionRecords.links(
            sessions,
            responses.map { SessionRecords.Sitting(it.optString("uid"), it.optLong("id"), it.optString("uid"), it.optString("surveyUid"), it.lngOrNull("completedAt") ?: 0L, !it.isLive) },
            room?.strOrNull("startSurveyUid"),
        )
        val questions = store.rows(T.QUESTIONS).groupBy { it.strOrNull("surveyUid") }
        val answers = live(T.ANSWERS).groupBy { it.strOrNull("responseUid") }
        val byUid = responses.associateBy { it.optString("uid") }
        val titles = store.rows(T.SURVEYS).associate { it.optString("uid") to it.optString("title") }
        fun said(response: JSONObject): List<SurveySitting.Said> {
            val asked = questions[response.strOrNull("surveyUid")].orEmpty().sortedBy { it.optInt("sortOrder") }
            val n = asked.withIndex().associate { (i, q) -> q.optString("uid") to i.toLong() }
            return SurveySitting.said(
                asked.map { q ->
                    SurveySitting.Asked(SurveyCodec.applyQuestionConfig(SurveyQuestion(n.getValue(q.optString("uid")), q.optString("prompt"),
                        SurveyCodec.typeFromTag(q.optString("type")) ?: SurveyQuestion.Type.FREE_RESPONSE), q.strOrNull("config") ?: "{}"), !q.isLive)
                },
                answers[response.optString("uid")].orEmpty().mapNotNull { a ->
                    n[a.strOrNull("questionUid")]?.let { SurveyAnswer(0, it, (a.opt("valueNumeric") as? Number)?.toDouble(), a.strOrNull("valueText")) }
                },
            )
        }

        val captures = buildList {
            live(T.PULSES).forEach { add(sessionOf(it) to SessionCapture(it.optString("uid"), SessionCapture.Kind.PULSE, it.timestampMs, it.intOrNull("tzOffsetMin"), listOfNotNull("pulse ${it.optInt("score")}", it.strOrNull("note")?.takeIf { n -> n.isNotBlank() }).joinToString(" · "))) }
            live(T.NOTES).forEach { add(sessionOf(it) to SessionCapture(it.optString("uid"), SessionCapture.Kind.NOTE, it.timestampMs, it.intOrNull("tzOffsetMin"), it.optString("text"))) }
            live(T.HUES).forEach { add(sessionOf(it) to SessionCapture(it.optString("uid"), SessionCapture.Kind.HUE, it.timestampMs, it.intOrNull("tzOffsetMin"), "", it.optInt("colorArgb"))) }
            live(T.AUDIO).forEach { add(sessionOf(it) to SessionCapture(it.optString("uid"), SessionCapture.Kind.AUDIO, it.timestampMs, it.intOrNull("tzOffsetMin"), it.strOrNull("text").orEmpty())) }
        }
        return SessionRecords.all(
            sessions, names, pieces,
            texts = pieces.associate { p -> p.final to noteByUid.getValue(p.final).let { (id, e) -> e.toPanelEntry(id) } },
            rows = others.mapNotNull { (id, e) -> sessionOf(e)?.takeIf { !e.optBoolean("isReset") }?.let { SessionRecords.Row(e.optString("uid"), it, e.toPanelEntry(id)) } },
            captures = captures.filter { it.first != null }.groupBy({ it.first!! }, { it.second }),
            starts = links.mapValues { (_, l) ->
                val r = l.sitting?.let { byUid[it] }
                if (r == null) StartAnswers("", emptyList(), away = true)
                else StartAnswers(titles[r.optString("surveyUid")].orEmpty(), said(r), byTime = l.byTime)
            },
            taken = responses.filter { it.isLive }.mapNotNull { r -> number[r.strOrNull("metricUid")]?.let { SessionRecords.Taken(it, r.lngOrNull("completedAt") ?: 0L, said(r)) } },
            saves = noteRows.filter { (_, e) -> !e.optBoolean("isReset") }.mapNotNull { (_, e) -> sessionOf(e)?.let { it to e.timestampMs } }.groupBy({ it.first }, { it.second }),
            now = now,
        )
    }

    fun versions(store: DesktopStore, piece: NotePiece): List<HistoryVersion> = piece.versions.mapNotNull { store.row(T.ENTRIES, it) }
        .sortedByDescending { it.timestampMs }
        .map { HistoryVersion(it.optString("uid"), SessionWords.moment(it.timestampMs, it.intOrNull("tzOffsetMin")), it.strOrNull("note").orEmpty(), it.strOrNull("valueText").orEmpty()) }
}

/** Where in a room's sessions the log is; [first]: one opened by itself, with no list under it. */
internal class SessionsPlace(val store: DesktopStore, val roomName: String, val roomId: Long, val first: String?) {
    /** The session open, the place in it, and the words looked for. */
    var open by mutableStateOf(first?.let { Triple(it, null as String?, "") })
    var query by mutableStateOf("")
    val list = androidx.compose.foundation.lazy.LazyListState()
}

/** One entry of a past session, or one version of its note, changed where it belongs. */
@Composable
internal fun PastVersionDialog(store: DesktopStore, uid: String, onClose: () -> Unit) {
    val row = store.row(T.ENTRIES, uid)
    val metric = row?.let { r -> store.rows(T.METRICS).firstOrNull { it.optString("uid") == r.optString("metricUid") } }
    EditStoredRowDialog(store, T.ENTRIES, uid, title = metric?.metricLabel() ?: "Entry", initialText = row?.strOrNull("note").orEmpty(),
        initialTags = row?.strOrNull("tags").orEmpty(), onClose = onClose)
}

/** A room's sessions in the log's place: the list with its find, and one session's page over it. */
@Composable
internal fun SessionsPane(
    place: SessionsPlace,
    onClose: () -> Unit,
    /** The room's entries as a timeline, as the log shows them. */
    onTimeline: (() -> Unit)? = null,
    during: (@Composable (sessionUid: String) -> Unit)? = null,
) {
    val store = place.store
    val roomName = place.roomName
    val revision by store.revision.collectAsState()
    val records by produceState<List<SessionRecord>?>(null, store, revision) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SessionDesk.records(store) }
    }
    var open by place::open
    var query by place::query
    val hits = rememberSessionFind(records.orEmpty(), query)
    val back = { if (place.first != null || open == null) onClose() else open = null }
    OnDismissRequest(true) { back() }

    var editing by remember { mutableStateOf<String?>(null) }
    editing?.let { uid -> PastVersionDialog(store, uid) { editing = null } }

    val o = open
    if (o == null) Column(Modifier.fillMaxSize().padding(16.dp)) {
        EuTopBar(roomName, onBack = { back() }, sub = records?.let { "${it.size} session${if (it.size == 1) "" else "s"}" } ?: "") {
            if (onTimeline != null) TextButton(onClick = onTimeline, modifier = Modifier.handCursor()) { EuLabel("Timeline") }
        }
        ScrollableList(Modifier.weight(1f), state = place.list) {
            sessionList(records.orEmpty(), query, { query = it }, hits) { key, at -> open = Triple(key, at, query) }
            if (records?.isEmpty() == true) item { Text("No sessions in this room yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp)) }
        }
    } else androidx.compose.runtime.key(o) {
        val player = remember { AudioPlayer() }
        var playing by remember { mutableStateOf<String?>(null) }
        DisposableEffect(Unit) { onDispose { player.stop() } }
        SessionPage(
            record = records?.firstOrNull { it.row.key == o.first }, roomName = roomName, onBack = { back() },
            modifier = Modifier.padding(16.dp), at = o.second, find = o.third,
            during = during?.let { d -> { d(o.first) } },
            doors = SessionDoors(
                openNote = { _, version -> editing = version },
                versions = { SessionDesk.versions(store, it) },
                editEntry = { _, key -> editing = key },
                audio = { key ->
                    val row = store.row(T.AUDIO, key)
                    val file = row?.let { File(store.folder, it.strOrNull("audioFile") ?: it.strOrNull("legacyFilePath") ?: it.optString("filePath")) }
                    val playable = remember(key) { file != null && player.canPlay(file) }
                    if (row != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val secs = row.optLong("durationMs") / 1000
                            Text(SessionWords.time(row.timestampMs, row.intOrNull("tzOffsetMin")) + "  recording %d:%02d".format(secs / 60, secs % 60), style = MaterialTheme.typography.bodyMedium)
                            row.strOrNull("text")?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        TextButton(enabled = playable, modifier = Modifier.handCursor(), onClick = {
                            if (playing == key) { player.stop(); playing = null }
                            else playing = if (file != null && player.play(file) { playing = null }) key else null
                        }) { EuLabel(if (playing == key) "Stop" else if (playable) "Play" else "Missing") }
                    }
                },
            ),
        )
    }
}
