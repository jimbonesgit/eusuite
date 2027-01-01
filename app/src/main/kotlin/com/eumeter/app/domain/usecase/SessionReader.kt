package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.label
import com.eumeter.app.ui.toPanelInputType
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.note.HistoryVersion
import com.eumeter.ui.room.NoteMark
import com.eumeter.ui.room.NotePiece
import com.eumeter.ui.room.SessionCapture
import com.eumeter.ui.room.SessionRecord
import com.eumeter.ui.room.SessionRecords
import com.eumeter.ui.room.SessionRow
import com.eumeter.ui.room.SessionWords
import com.eumeter.ui.room.StartAnswers
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyCodec
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.ui.survey.SurveySitting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import javax.inject.Inject

/**
 * A room's sessions as their pages show them (ui-core SessionRecords holds every rule; here the rows are fetched).
 * Only the texts a page shows are read, never every saved version of every note.
 */
class SessionReader @Inject constructor(
    private val roomDao: RoomDao,
    private val entryDao: MetricEntryDao,
    private val surveyDao: SurveyDao,
    private val metrics: MetricRepository,
    private val pulseDao: PulseDao,
    private val noteDao: NoteDao,
    private val hueDao: HueDao,
    private val audioDao: AudioDao,
    private val annotationDao: AnnotationDao,
) {
    private class Caught(val pulses: List<PulseEntity>, val notes: List<NoteEntity>, val hues: List<HueEntity>, val audio: List<AudioEntity>)

    /** The sessions of [roomId], newest first, again on every change; [only]: that one alone. */
    fun observe(roomId: Long, only: Long? = null): Flow<List<SessionRecord>> = combine(
        combine(roomDao.observeSessions(), roomDao.observeRooms(), annotationDao.observeAll()) { s, _, a ->
            // what the person wrote about a session in the log is on its page too
            val about = a.filter { it.entryKind == "ROOM_SESSION" }.associate { it.entryId to listOfNotNull(it.text, it.tags).filter { t -> t.isNotBlank() }.joinToString("\n") }
            s.filter { it.roomId == roomId } to about
        },
        combine(entryDao.observeLastChange(), surveyDao.observeAllResponses()) { _, _ -> },
        metrics.observeAll(),
        combine(pulseDao.observeAll(), noteDao.observeAll(), hueDao.observeAll(), audioDao.observeAll()) { p, n, h, a -> Caught(p, n, h, a) },
    ) { sessions, _, ms, caught -> Triple(sessions, ms, caught) }
        .conflate()
        .map { (sessions, ms, caught) -> read(roomId, only, sessions.first, sessions.second, ms, caught) }
        .flowOn(Dispatchers.Default)

    private suspend fun read(roomId: Long, only: Long?, all: List<RoomSessionEntity>, about: Map<Long, String>, ms: List<Metric>, caught: Caught): List<SessionRecord> {
        val rows = all.map { it.row().copy(note = about[it.id]?.takeIf { t -> t.isNotBlank() }) }
        val shown = if (only == null) rows else rows.filter { it.key == only.toString() }
        if (shown.isEmpty()) return emptyList()
        val keys = shown.map { it.key }.toSet()
        val config = runCatching { JSONObject(roomDao.getRoomById(roomId)?.config ?: "{}") }.getOrElse { JSONObject() }
        val marks = entryDao.sessionMarks(roomId)
        val (noteMarks, others) = marks.partition { it.inputType == "NOTE" || it.inputType == "TODO" }
        val pieces = SessionRecords.pieces(
            noteMarks.map { NoteMark(it.id.toString(), it.metricId, it.timestamp, it.sessionId?.toString(), it.isReset, it.hasText, it.uid, com.eumeter.app.domain.sync.VersionGraph.parentsOf(it.basedOnUids)) },
            rows, config.optBoolean("sessionCleanSlate", true),
        ).filter { it.session in keys }
        val want = pieces.map { it.final.toLong() } + others.filter { !it.isReset && it.sessionId?.toString() in keys }.map { it.id }
        val full = want.chunked(CHUNK).flatMap { entryDao.getByIds(it) }.associateBy { it.id }

        val sittings = surveyDao.getAllResponses()
        val links = SessionRecords.links(
            rows,
            sittings.map { SessionRecords.Sitting(it.id.toString(), it.id, it.uid, it.surveyId.toString(), it.completedAt, it.deletedAt != null) },
            config.optLong("startSurveyId", -1L).takeIf { it > 0 }?.toString(),
        ).filterKeys { it in keys }
        val tiles = others.filter { it.inputType == "SURVEY" }.map { it.metricId }.toSet()
        val from = shown.minOf { it.startedAt }
        val onTiles = sittings.filter { it.deletedAt == null && it.metricId in tiles && it.completedAt >= from }
        val said = saidOf((links.values.mapNotNull { it.sitting?.toLong() } + onTiles.map { it.id }).distinct(), sittings.associate { it.id to it.surveyId })
        val titles = links.values.mapNotNull { it.sitting }.distinct()
            .associateWith { k -> sittings.first { it.id == k.toLong() }.surveyId.let { surveyDao.getSurveyById(it)?.title }.orEmpty() }

        return SessionRecords.all(
            shown,
            names = ms.associate { it.id to SessionRecords.Named(it.label(), it.inputType.toPanelInputType()) },
            pieces = pieces,
            texts = pieces.mapNotNull { p -> full[p.final.toLong()]?.let { p.final to it.panelEntry() } }.toMap(),
            rows = others.mapNotNull { o -> full[o.id]?.let { SessionRecords.Row(o.id.toString(), o.sessionId.toString(), it.panelEntry()) } },
            captures = captures(caught, keys),
            starts = links.mapValues { (_, l) ->
                if (l.sitting == null) StartAnswers("", emptyList(), away = true)
                else StartAnswers(titles[l.sitting].orEmpty(), said[l.sitting!!.toLong()].orEmpty(), byTime = l.byTime)
            },
            taken = onTiles.map { SessionRecords.Taken(it.metricId!!, it.completedAt, said[it.id].orEmpty()) },
            saves = noteMarks.filter { !it.isReset && it.sessionId != null }.groupBy({ it.sessionId.toString() }, { it.timestamp }),
            now = System.currentTimeMillis(),
        )
    }

    private suspend fun saidOf(responses: List<Long>, surveyOf: Map<Long, Long>): Map<Long, List<SurveySitting.Said>> {
        if (responses.isEmpty()) return emptyMap()
        val asked = responses.mapNotNull { surveyOf[it] }.distinct().chunked(CHUNK).flatMap { surveyDao.questionsEverOf(it) }.groupBy { it.surveyId }
        val answers = responses.chunked(CHUNK).flatMap { surveyDao.answersOf(it) }.groupBy { it.responseId }
        return responses.associateWith { id ->
            SurveySitting.said(
                asked[surveyOf[id]].orEmpty().map { SurveySitting.Asked(it.question(), it.deletedAt != null) },
                answers[id].orEmpty().map { SurveyAnswer(it.id, it.questionId, it.valueNumeric, it.valueText) },
            )
        }
    }

    /** The versions of a note's [piece], newest first, each with its text. */
    suspend fun versions(piece: NotePiece): List<HistoryVersion> =
        piece.versions.map { it.toLong() }.chunked(CHUNK).flatMap { entryDao.getByIds(it) }.sortedByDescending { it.timestamp }
            .map { HistoryVersion(it.id.toString(), SessionWords.moment(it.timestamp, it.tzOffsetMin), it.note?.takeIf { n -> n.isNotBlank() }.orEmpty(), it.valueText.orEmpty()) }

    private fun captures(c: Caught, keys: Set<String>): Map<String, List<SessionCapture>> = buildList {
        c.pulses.forEach { add(it.sessionId to SessionCapture("p${it.id}", SessionCapture.Kind.PULSE, it.timestamp, it.tzOffsetMin, listOfNotNull("pulse ${it.score}", it.note?.takeIf { n -> n.isNotBlank() }).joinToString(" · "))) }
        c.notes.forEach { add(it.sessionId to SessionCapture("n${it.id}", SessionCapture.Kind.NOTE, it.timestamp, it.tzOffsetMin, it.text)) }
        c.hues.forEach { add(it.sessionId to SessionCapture("h${it.id}", SessionCapture.Kind.HUE, it.timestamp, it.tzOffsetMin, "", it.colorArgb)) }
        c.audio.forEach { add(it.sessionId to SessionCapture("a${it.id}", SessionCapture.Kind.AUDIO, it.timestamp, it.tzOffsetMin, it.text.orEmpty())) }
    }.filter { it.first?.toString() in keys }.groupBy({ it.first.toString() }, { it.second })

    private companion object { const val CHUNK = 200 }
}

internal fun RoomSessionEntity.row() = SessionRow(id.toString(), startedAt, endedAt, tzOffsetMin, pausedAccumMs, pauseStartedAt, pauses, paramsJson)

internal fun QuestionEntity.question(): SurveyQuestion = SurveyCodec.applyQuestionConfig(
    SurveyQuestion(id = id, prompt = prompt, type = SurveyCodec.typeFromTag(type) ?: SurveyQuestion.Type.FREE_RESPONSE, isRequired = isRequired), config,
)

private fun MetricEntryEntity.panelEntry() = PanelEntry(
    id = id, metricId = metricId, timestamp = timestamp, valueNumeric = valueNumeric, valueInt = valueInt, valueBool = valueBool,
    valueText = valueText, note = note, isBackfill = isBackfill, tags = tags, sessionId = sessionId, tzOffsetMin = tzOffsetMin, uid = uid, editLockedAt = editLockedAt,
)
