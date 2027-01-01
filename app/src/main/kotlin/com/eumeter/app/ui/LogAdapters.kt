package com.eumeter.app.ui

import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Pulse
import com.eumeter.ui.log.LogAudio
import com.eumeter.ui.log.LogHue
import com.eumeter.ui.log.LogNote
import com.eumeter.ui.log.LogPulse
import com.eumeter.ui.log.LogSession
import com.eumeter.ui.log.LogSurveyResponse
import com.eumeter.ui.survey.SurveyResponse

/**
 * The Android end of the shared LOG surface — Room entities in, the shared
 * [com.eumeter.ui.log.LogSource] models out.
 *
 * The same arrangement [PanelAdapters] makes for the home grid, one screen
 * along. It exists for the same reason: the log's rules (what belongs in
 * which stream, how rooms are sectioned off, how days are grouped, what the
 * browse counts mean) were written twice — once in this package's
 * LogViewModel against Room entities, once in :ui-core against export rows —
 * with the same class names on both sides. Two copies of one set of rules is
 * how the phone and the desktop end up disagreeing about what the record
 * says, which is the one thing they must never do.
 *
 * So the rules live in :ui-core's LogEngine, and this file is the edge that
 * feeds it. Nothing here decides anything: every function below is a
 * field-for-field restatement of one row.
 */

fun Pulse.toLogPulse(): LogPulse = LogPulse(
    id          = id,
    uid          = "",
    timestamp    = timestamp,
    editLockedAt = editLockedAt,
    // The phone stores a pulse as an Int score; the shared model widens it
    // so the desktop's export rows (which may carry a decimal) fit too.
    value       = score.toDouble(),
    note        = note,
    tags        = tags,
    // Pulse is a DOMAIN model and drops the capture zone; rows rendered from
    // it fall back to the device zone, exactly as they did before.
    tzOffsetMin = null,
    sessionId   = sessionId,
    roomId      = roomId,
    inRoomOnly  = inRoomOnly,
)

fun NoteEntity.toLogNote(): LogNote = LogNote(
    id           = id,
    uid          = uid,
    text         = text,
    timestamp    = timestamp,
    type         = type,
    tags         = tags,
    tzOffsetMin  = tzOffsetMin,
    sessionId    = sessionId,
    roomId       = roomId,
    inRoomOnly   = inRoomOnly,
    periodAnchor = periodAnchor,
)

fun HueEntity.toLogHue(): LogHue = LogHue(
    id          = id,
    uid         = uid,
    colorArgb   = colorArgb,
    timestamp   = timestamp,
    tags        = tags,
    tzOffsetMin = tzOffsetMin,
    sessionId   = sessionId,
    roomId      = roomId,
    inRoomOnly  = inRoomOnly,
)

fun AudioEntity.toLogAudio(): LogAudio = LogAudio(
    id          = id,
    uid         = uid,
    filePath    = filePath,
    durationMs  = durationMs,
    timestamp   = timestamp,
    text        = text,
    tags        = tags,
    tzOffsetMin = tzOffsetMin,
    sessionId   = sessionId,
    roomId      = roomId,
    inRoomOnly  = inRoomOnly,
)

/** [roomName] is looked up by the caller, which holds the room list. */
fun RoomSessionEntity.toLogSession(roomName: String, recordedAt: List<Long> = emptyList()): LogSession = LogSession(
    id          = id,
    uid         = uid,
    roomId      = roomId,
    roomName    = roomName,
    startedAt   = startedAt,
    endedAt     = endedAt,
    // A visit's note is the room's own record of it; the session row itself
    // carries none on this platform.
    note          = null,
    tzOffsetMin   = tzOffsetMin,
    pausedAccumMs = pausedAccumMs,
    paramsJson     = paramsJson,
    pauseStartedAt = pauseStartedAt,
    pauses = pauses,
    recordedAt = recordedAt,
)

/** [surveyTitle] is looked up by the caller, which holds the survey list. */
fun SurveyResponse.toLogSurveyResponse(surveyTitle: String): LogSurveyResponse =
    LogSurveyResponse(
        id          = id,
        uid         = "",
        surveyId    = surveyId,
        surveyTitle = surveyTitle,
        timestamp   = completedAt,
        tzOffsetMin = null,
        roomId      = null,
    )

fun List<Pulse>.toLogPulses(): List<LogPulse> = map { it.toLogPulse() }
fun List<NoteEntity>.toLogNotes(): List<LogNote> = map { it.toLogNote() }
fun List<HueEntity>.toLogHues(): List<LogHue> = map { it.toLogHue() }
fun List<AudioEntity>.toLogAudios(): List<LogAudio> = map { it.toLogAudio() }
fun List<MetricEntry>.toLogEntries() = map { it.toPanelEntry() }
