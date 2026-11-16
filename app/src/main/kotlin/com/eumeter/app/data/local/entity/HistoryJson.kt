package com.eumeter.app.data.local.entity

import com.eumeter.app.domain.sync.SyncStamp
import org.json.JSONObject

/**
 * Row → JSON snapshots for sync_history (SYNC_ENGINE_SPEC.md §4a): the full
 * superseded version, field names matching the data.json export so history
 * readers and record readers share one vocabulary.
 *
 * Only entities whose updates are USER CONTENT edits get a serializer —
 * surveys/questions are versioned by survey_versions already, room_sessions
 * updates are timing bookkeeping (pause/resume), and the remaining tables are
 * append-only. JSONObject.NULL is deliberate for null fields: absent-vs-null
 * ambiguity is what it avoids.
 */

fun historyRowFor(
    uid: String,
    entityKind: String,
    snapshot: JSONObject,
    reason: String = "edit",
): SyncHistoryEntity =
    SyncHistoryEntity(
        uid = uid,
        entityKind = entityKind,
        snapshotJson = snapshot.toString(),
        reason = reason,
        recordedAt = SyncStamp.now(),
        writerId = SyncStamp.writerId,
    )

private fun JSONObject.putSyncStamps(uid: String, updatedAt: Long, writerId: String) = apply {
    put("uid", uid)
    put("updatedAt", updatedAt)
    put("writerId", writerId.ifBlank { JSONObject.NULL })
}

fun PulseEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("score", score)
    put("timestamp", timestamp)
    put("editLockedAt", editLockedAt ?: JSONObject.NULL)
    put("note", note ?: JSONObject.NULL)
    put("tags", tags ?: JSONObject.NULL)
    put("tzOffsetMin", tzOffsetMin ?: JSONObject.NULL)
    put("tzId", tzId ?: JSONObject.NULL)
    put("sessionId", sessionId ?: JSONObject.NULL)
    put("roomId", roomId ?: JSONObject.NULL)
    put("inRoomOnly", inRoomOnly)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun NoteEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("text", text)
    put("timestamp", timestamp)
    put("type", type)
    put("tags", tags ?: JSONObject.NULL)
    put("tzOffsetMin", tzOffsetMin ?: JSONObject.NULL)
    put("tzId", tzId ?: JSONObject.NULL)
    put("sessionId", sessionId ?: JSONObject.NULL)
    put("roomId", roomId ?: JSONObject.NULL)
    put("inRoomOnly", inRoomOnly)
    put("periodAnchor", periodAnchor ?: JSONObject.NULL)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun HueEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("colorArgb", colorArgb)
    put("timestamp", timestamp)
    put("tags", tags ?: JSONObject.NULL)
    put("tzOffsetMin", tzOffsetMin ?: JSONObject.NULL)
    put("tzId", tzId ?: JSONObject.NULL)
    put("sessionId", sessionId ?: JSONObject.NULL)
    put("roomId", roomId ?: JSONObject.NULL)
    put("inRoomOnly", inRoomOnly)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun AudioEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("filePath", filePath)
    put("durationMs", durationMs)
    put("timestamp", timestamp)
    put("tags", tags ?: JSONObject.NULL)
    put("text", text ?: JSONObject.NULL)
    put("tzOffsetMin", tzOffsetMin ?: JSONObject.NULL)
    put("tzId", tzId ?: JSONObject.NULL)
    put("sessionId", sessionId ?: JSONObject.NULL)
    put("roomId", roomId ?: JSONObject.NULL)
    put("inRoomOnly", inRoomOnly)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun MetricEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("inputType", inputType)
    put("surveyId", surveyId ?: JSONObject.NULL)
    put("config", config ?: JSONObject.NULL)
    put("unit", unit ?: JSONObject.NULL)
    put("icon", icon ?: JSONObject.NULL)
    put("completeColorHex", completeColorHex ?: JSONObject.NULL)
    put("incompleteColorHex", incompleteColorHex ?: JSONObject.NULL)
    put("description", description ?: JSONObject.NULL)
    put("groupTag", groupTag ?: JSONObject.NULL)
    put("tags", tags ?: JSONObject.NULL)
    put("editLockMode", editLockMode)
    put("editGraceMinutes", editGraceMinutes ?: JSONObject.NULL)
    put("isArchived", isArchived)
    put("createdAt", createdAt)
    put("lifecycleLog", lifecycleLog ?: JSONObject.NULL)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun MetricEntryEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("metricId", metricId)
    put("timestamp", timestamp)
    put("valueNumeric", valueNumeric ?: JSONObject.NULL)
    put("valueInt", valueInt ?: JSONObject.NULL)
    put("valueBool", valueBool ?: JSONObject.NULL)
    put("valueText", valueText ?: JSONObject.NULL)
    put("note", note ?: JSONObject.NULL)
    put("editLockedAt", editLockedAt ?: JSONObject.NULL)
    put("isSummary", isSummary)
    put("isReset", isReset)
    put("isBackfill", isBackfill)
    put("tags", tags ?: JSONObject.NULL)
    put("tzOffsetMin", tzOffsetMin ?: JSONObject.NULL)
    put("tzId", tzId ?: JSONObject.NULL)
    put("sessionId", sessionId ?: JSONObject.NULL)
    put("basedOnUids", basedOnUids ?: JSONObject.NULL)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun RoomEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("config", config)
    put("createdAt", createdAt)
    put("isArchived", isArchived)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun DrawerEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("parentUid", parentUid ?: JSONObject.NULL)
    put("roomUid", roomUid ?: JSONObject.NULL)
    put("createdAt", createdAt)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    put("folderLink", folderLink ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}

fun AnnotationEntity.toHistoryJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("entryKind", entryKind)
    put("entryId", entryId)
    put("text", text)
    put("tags", tags ?: JSONObject.NULL)
    put("createdAt", createdAt)
    put("deletedAt", deletedAt ?: JSONObject.NULL)
    putSyncStamps(uid, updatedAt, writerId)
}
